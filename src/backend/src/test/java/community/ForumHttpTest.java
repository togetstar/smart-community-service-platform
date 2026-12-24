package community;

import community.common.Digests;
import community.common.Inputs.Paging;
import community.integration.HideResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import community.post.BoardAdminService;
import community.post.PostService;
import community.interaction.InteractionService;

import javax.sql.DataSource;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.concurrent.Executors;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
        "spring.datasource.url=jdbc:h2:mem:forum;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa","spring.datasource.password=","spring.flyway.enabled=false",
        "community.allowed-origins=http://localhost:5173"
})
class ForumHttpTest {
    private static final JsonMapper JSON=JsonMapper.builder().build();
    private static final String BODY="{\"boardId\":\"12\",\"title\":\"测试帖子100%_\",\"body\":\"测试正文\"}";
    private static final HttpClient CLIENT=HttpClient.newHttpClient();
    @LocalServerPort int port;
    @Autowired JdbcTemplate db;
    @Autowired DataSource dataSource;
    @Autowired PlatformTransactionManager transactions;
    @Autowired BoardAdminService boards;
    @Autowired PostService posts;
    @Autowired InteractionService interactions;
    @Autowired community.integration.ForumPorts.Accounts accounts;
    @Autowired community.integration.ForumPorts.Notifications notifications;
    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean
    community.integration.ForumPorts.Governance governance;
    private static final String MYSQL_URL=System.getenv("FORUM_TEST_MYSQL_URL");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        if (MYSQL_URL==null||MYSQL_URL.isBlank()) return;
        if (!MYSQL_URL.matches("jdbc:mysql://127\\.0\\.0\\.1:[0-9]+/community_m2m3_test(?:\\?.*)?")) {
            throw new IllegalArgumentException("Use an isolated loopback database named community_m2m3_test");
        }
        registry.add("spring.datasource.url", () -> MYSQL_URL);
        registry.add("spring.datasource.username", () -> System.getenv().getOrDefault("FORUM_TEST_MYSQL_USER","root"));
        registry.add("spring.datasource.password", () -> System.getenv().getOrDefault("FORUM_TEST_MYSQL_PASSWORD",""));
    }

    @BeforeEach
    void fixture() throws Exception {
        testsupport.ForumFixtures.reset(db,dataSource,usingMysql());
    }

    @Test
    void publishReplaySearchEditAndDelete() throws Exception {
        assertThat(request("GET","/boards",null,null,null).json().get("items").size()).isEqualTo(2);
        var first=request("POST","/posts",1,BODY,"key-1");
        assertThat(first.status()).isEqualTo(201);
        String id=first.json().get("postId").asText();
        var again=request("POST","/posts",1,BODY,"key-1");
        assertThat(again.status()).isEqualTo(200);
        assertThat(again.json().get("postId").asText()).isEqualTo(id);
        assertThat(request("POST","/posts",1,BODY.replace("测试正文","变更正文"),"key-1").code())
                .isEqualTo("IDEMPOTENCY_CONFLICT");
        assertThat(request("GET","/posts?q=100%25_",null,null,null).json().get("items").size()).isEqualTo(1);
        assertThat(request("GET","/posts?boardId=14",null,null,null).status()).isEqualTo(404);
        assertThat(request("PATCH","/posts/"+id,2,"{\"title\":\"他人\"}",null).status()).isEqualTo(404);
        assertThat(request("PATCH","/posts/"+id,1,"{\"boardId\":\"14\"}",null).status()).isEqualTo(409);
        assertThat(request("PATCH","/posts/"+id,1,"{\"boardId\":\"13\",\"title\":\"修改后\"}",null).status()).isEqualTo(200);
        assertThat(request("GET","/posts?boardId=13",null,null,null).json().get("items").size()).isEqualTo(1);
        assertThat(request("GET","/me/posts",2,null,null).json().get("items").size()).isZero();
        assertThat(request("POST","/posts",1,BODY,"key-1").status()).isEqualTo(200);
        assertThat(request("DELETE","/posts/"+id,1,null,null).status()).isEqualTo(204);
        assertThat(request("DELETE","/posts/"+id,1,null,null).status()).isEqualTo(204);
        assertThat(request("GET","/posts/"+id,null,null,null).status()).isEqualTo(404);
        assertThat(request("POST","/posts",1,BODY,"key-1").json().get("postId").asText()).isEqualTo(id);
        assertThat(count("post")).isEqualTo(1);
    }

    @Test
    void permissionsAndAnonymousProjection() throws Exception {
        assertThat(request("POST","/posts",null,BODY,"x").status()).isEqualTo(401);
        assertThat(request("POST","/posts",1,BODY,null).status()).isEqualTo(400);
        assertThat(request("POST","/posts",1,BODY.replace("12","14"),"x").code()).isEqualTo("BOARD_UNAVAILABLE");
        insertRestriction(1,"POST");
        assertThat(request("POST","/posts",1,BODY,"x").code()).isEqualTo("POSTING_RESTRICTED");
        db.update("DELETE FROM user_restriction");
        String anonymous=BODY.substring(0,BODY.length()-1)+",\"isAnonymous\":true}";
        String id=publish(1,anonymous,"x");
        var own=request("GET","/posts/"+id,1,null,null).json();
        assertThat(own.get("author").has("userId")).isFalse();
        assertThat(own.get("viewer").get("isAuthor").asBoolean()).isTrue();
        assertThat(request("GET","/posts/"+id,2,null,null).json().get("viewer").get("isAuthor").asBoolean()).isFalse();
        assertThat(request("GET","/posts/"+id,null,null,null).json().get("viewer").isNull()).isTrue();
        assertThat(request("PUT","/posts/"+id+"/comment-setting",2,"{\"commentsEnabled\":false}",null).status()).isEqualTo(404);
        assertThat(request("POST","/posts",1,BODY.substring(0,BODY.length()-1)+",\"authorId\":\"2\"}","y").status()).isEqualTo(400);
        var unauthorizedOrigin=HttpRequest.newBuilder(URI.create("http://localhost:"+port+"/api/posts"))
                .header("Cookie","community_session=token1").header("Idempotency-Key","other")
                .header("Origin","https://invalid.example").header("Content-Type","application/json")
                .POST(HttpRequest.BodyPublishers.ofString(BODY)).build();
        assertThat(CLIENT.send(unauthorizedOrigin,HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(403);
    }

    @Test
    void interactionAndLostVisibility() throws Exception {
        String id=publish(1,BODY,"x");
        for(int i=0;i<2;i++) assertThat(request("PUT","/posts/"+id+"/like",2,null,null).json()
                .get("likeCount").asLong()).isEqualTo(1);
        assertThat(count("post_like")).isEqualTo(1);
        assertThat(request("DELETE","/posts/"+id+"/like",2,null,null).json().get("likeCount").asLong()).isZero();
        assertThat(request("DELETE","/posts/"+id+"/like",2,null,null).json().get("liked").asBoolean()).isFalse();
        request("PUT","/posts/"+id+"/favorite",2,null,null);
        request("PUT","/posts/"+id+"/favorite",2,null,null);
        request("PUT","/posts/"+id+"/favorite",3,null,null);
        assertThat(count("favorite")).isEqualTo(2);
        var created=request("POST","/posts/"+id+"/comments",2,"{\"body\":\"新评论\"}",null);
        assertThat(created.status()).isEqualTo(201);
        String comment=created.json().get("comment").get("id").asText();
        assertThat(count("notification")).isEqualTo(1);
        assertThat(db.queryForObject("SELECT event_id FROM notification",String.class)).isEqualTo(comment);
        assertThat(request("PUT","/posts/"+id+"/comment-setting",1,"{\"commentsEnabled\":false}",null).status()).isEqualTo(200);
        assertThat(request("POST","/posts/"+id+"/comments",2,"{\"body\":\"再评论\"}",null).code()).isEqualTo("COMMENTS_CLOSED");
        assertThat(request("GET","/posts/"+id,null,null,null).json().get("commentCount").asLong()).isEqualTo(1);
        assertThat(request("DELETE","/comments/"+comment,3,null,null).status()).isEqualTo(404);
        assertThat(request("DELETE","/comments/"+comment,2,null,null).json().get("commentCount").asLong()).isZero();
        assertThat(request("DELETE","/comments/"+comment,2,null,null).json().get("commentCount").asLong()).isZero();
        request("DELETE","/posts/"+id,1,null,null);
        assertThat(request("PUT","/posts/"+id+"/like",2,null,null).status()).isEqualTo(404);
        var item=request("GET","/me/favorites",2,null,null).json().get("items").get(0);
        assertThat(item.get("available").asBoolean()).isFalse();
        assertThat(item.get("post").isNull()).isTrue();
        assertThat(request("DELETE","/posts/"+id+"/favorite",2,null,null).status()).isEqualTo(200);
        assertThat(request("DELETE","/posts/"+id+"/favorite",2,null,null).status()).isEqualTo(200);
        assertThat(count("favorite")).isEqualTo(1);
    }

    @Test
    void notificationFailureRollsBackComment() throws Exception {
        String id=publish(1,BODY,"x");
        db.execute("ALTER TABLE notification ADD CONSTRAINT reject_comment CHECK(type <> 'COMMENT')");
        var failed=request("POST","/posts/"+id+"/comments",2,"{\"body\":\"评论\"}",null);
        assertThat(failed.status()).isEqualTo(503);
        assertThat(failed.code()).isEqualTo("SERVICE_UNAVAILABLE");
        assertThat(count("comment")).isZero();
        assertThat(count("notification")).isZero();
        db.execute("ALTER TABLE notification DROP " +(usingMysql()?"CHECK":"CONSTRAINT")+" reject_comment");
        assertThat(request("POST","/posts/"+id+"/comments",2,"{\"body\":\"评论\"}",null).status()).isEqualTo(201);
        assertThat(count("comment")).isEqualTo(1);
        assertThat(count("notification")).isEqualTo(1);
    }

    @Test
    void concurrentSameKeyAndSameLike() throws Exception {
        try(var executor=Executors.newVirtualThreadPerTaskExecutor()) {
            var one=executor.submit(() -> request("POST","/posts",1,BODY,"same"));
            var two=executor.submit(() -> request("POST","/posts",1,BODY,"same"));
            var first=one.get(); var second=two.get();
            assertThat(java.util.List.of(first.status(),second.status())).containsExactlyInAnyOrder(201,200);
            String id=first.json().get("postId").asText();
            assertThat(second.json().get("postId").asText()).isEqualTo(id);
            assertThat(count("post")).isEqualTo(1);
            var like=executor.submit(() -> request("PUT","/posts/"+id+"/like",2,null,null));
            var duplicate=executor.submit(() -> request("PUT","/posts/"+id+"/like",2,null,null));
            assertThat(like.get().status()).isEqualTo(200);
            assertThat(duplicate.get().status()).isEqualTo(200);
            assertThat(count("post_like")).isEqualTo(1);
        }
    }

    @Test
    void commentRestrictionsAndReopening() throws Exception {
        String id=publish(1,BODY,"x");
        insertRestriction(2,"COMMENT");
        assertThat(request("POST","/posts/"+id+"/comments",2,"{\"body\":\"评论\"}",null).code())
                .isEqualTo("COMMENTING_RESTRICTED");
        db.update("DELETE FROM user_restriction");
        request("PUT","/posts/"+id+"/comment-setting",1,"{\"commentsEnabled\":false}",null);
        request("PUT","/posts/"+id+"/comment-setting",1,"{\"commentsEnabled\":true}",null);
        assertThat(request("POST","/posts/"+id+"/comments",2,"{\"body\":\"   \"}",null).status()).isEqualTo(400);
        assertThat(count("notification")).isZero();
        assertThat(request("POST","/posts/"+id+"/comments",2,"{\"body\":\"有效\"}",null).status()).isEqualTo(201);
    }

    @Test
    void moderationAndBoardChangesJoinCallerTransaction() throws Exception {
        String id=publish(1,BODY.substring(0,BODY.length()-1)+",\"isAnonymous\":true}","x");
        String comment=request("POST","/posts/"+id+"/comments",2,"{\"body\":\"评论\"}",null)
                .json().get("comment").get("id").asText();
        var tx=new TransactionTemplate(transactions);
        tx.executeWithoutResult(status -> {
            assertThat(posts.getRealAuthor(Long.parseLong(id))).isEqualTo(1);
            assertThat(boards.disable(12).status()).isEqualTo("DISABLED");
            assertThat(interactions.hideComment(Long.parseLong(comment),3,"原因")).isEqualTo(new HideResult(HideResult.Status.HIDDEN,true));
            assertThat(posts.hide(Long.parseLong(id),3,"原因")).isEqualTo(new HideResult(HideResult.Status.HIDDEN,true));
            status.setRollbackOnly();
        });
        assertThat(request("GET","/posts/"+id,null,null,null).json().get("commentCount").asLong()).isEqualTo(1);
        assertThat(request("GET","/posts?boardId=12",null,null,null).status()).isEqualTo(200);
        tx.executeWithoutResult(status -> {
            assertThat(boards.disable(12).status()).isEqualTo("DISABLED");
            interactions.hideComment(Long.parseLong(comment),3,"原因");
            posts.hide(Long.parseLong(id),3,"原因");
        });
        assertThat(request("GET","/posts/"+id,null,null,null).status()).isEqualTo(404);
        assertThat(request("POST","/posts",1,BODY,"new").code()).isEqualTo("BOARD_UNAVAILABLE");
        assertThat(request("POST","/posts",1,BODY.substring(0,BODY.length()-1)+",\"isAnonymous\":true}","x").status()).isEqualTo(200);
    }

    @Test
    void commentWaitingForClosedParentIsRejected() throws Exception {
        String id=publish(1,BODY,"x");
        var locked=new CountDownLatch(1);
        var allowCommit=new CountDownLatch(1);
        try(var executor=Executors.newVirtualThreadPerTaskExecutor()) {
            var close=executor.submit(() -> new TransactionTemplate(transactions).executeWithoutResult(tx -> {
                posts.lockPostForWrite(Long.parseLong(id));
                posts.setCommentsEnabledLocked(Long.parseLong(id),false);
                locked.countDown();
                try {
                    if(!allowCommit.await(5,TimeUnit.SECONDS)) throw new IllegalStateException("commit barrier timeout");
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(error);
                }
            }));
            assertThat(locked.await(5,TimeUnit.SECONDS)).isTrue();
            var add=executor.submit(() -> request("POST","/posts/"+id+"/comments",2,"{\"body\":\"并发评论\"}",null));
            allowCommit.countDown();
            close.get(5,TimeUnit.SECONDS);
            assertThat(add.get(5,TimeUnit.SECONDS).code()).isEqualTo("COMMENTS_CLOSED");
            assertThat(count("comment")).isZero();
            assertThat(count("notification")).isZero();
        }
    }

    @Test
    void filteringPaginationAndPrivateFields() throws Exception {
        String visible=publish(1,BODY,"visible");
        String other=publish(2,"{\"boardId\":\"13\",\"title\":\"另一板块\",\"body\":\"测试正文\"}","other");
        String hidden=publish(1,BODY.replace("测试帖子","隐藏帖子"),"hidden");
        String deleted=publish(1,BODY.replace("测试帖子","删除帖子"),"deleted");
        var tx=new TransactionTemplate(transactions);
        tx.executeWithoutResult(s->posts.hide(Long.parseLong(hidden),3,"处置"));
        request("DELETE","/posts/"+deleted,1,null,null);
        assertThat(request("GET","/posts?boardId=12&q=100%25_",null,null,null).json().get("items").size()).isEqualTo(1);
        assertThat(request("GET","/posts?boardId=12&q=%25%25",null,null,null).json().get("items").size()).isZero();
        assertThat(request("GET","/posts?boardId=13&q=测试正文",null,null,null).json().get("items").get(0).get("id").asText())
                .isEqualTo(other);
        var first=request("GET","/posts?page=1&pageSize=1",null,null,null).json();
        assertThat(first.get("hasNext").asBoolean()).isTrue();
        var second=request("GET","/posts?page=2&pageSize=1",null,null,null).json();
        assertThat(second.get("hasNext").asBoolean()).isFalse();
        assertThat(first.get("items").get(0).get("id").asText()).isNotEqualTo(second.get("items").get(0).get("id").asText());
        assertThat(request("GET","/posts?page=3&pageSize=1",null,null,null).json().get("items").size()).isZero();

        request("PUT","/posts/"+visible+"/like",2,null,null);
        request("PUT","/posts/"+visible+"/favorite",3,null,null);
        String c1=request("POST","/posts/"+visible+"/comments",2,"{\"body\":\"可见评论\"}",null).json().get("comment").get("id").asText();
        String c2=request("POST","/posts/"+visible+"/comments",3,"{\"body\":\"隐藏评论\"}",null).json().get("comment").get("id").asText();
        tx.executeWithoutResult(s->interactions.hideComment(Long.parseLong(c2),1,"处置"));
        var b=request("GET","/posts/"+visible+"?commentPageSize=1",2,null,null).json();
        assertThat(b.get("viewer").get("liked").asBoolean()).isTrue();
        assertThat(b.get("viewer").get("favorited").asBoolean()).isFalse();
        assertThat(b.get("commentCount").asLong()).isEqualTo(1);
        assertThat(b.get("comments").get("items").get(0).get("id").asText()).isEqualTo(c1);
        var c=request("GET","/posts/"+visible,3,null,null).json();
        assertThat(c.get("viewer").get("liked").asBoolean()).isFalse();
        assertThat(c.get("viewer").get("favorited").asBoolean()).isTrue();
        assertThat(c.toString()).doesNotContain("password_hash","email","token_digest","隐藏评论");
        assertThat(request("GET","/posts/"+visible+"?commentPage=2&commentPageSize=1",2,null,null)
                .json().get("comments").get("items").size()).isZero();
    }

    @Test
    void lostResponseReplayAndDistinctSubmissionKeys() throws Exception {
        var lost=HttpRequest.newBuilder(URI.create("http://localhost:"+port+"/api/posts"))
                .header("Cookie","community_session=token1").header("Idempotency-Key","CaseKey")
                .header("Origin","http://localhost:5173").header("Content-Type","application/json")
                .POST(HttpRequest.BodyPublishers.ofString(BODY)).build();
        // The client deliberately discards the first successful response's body.
        assertThat(CLIENT.send(lost,HttpResponse.BodyHandlers.discarding()).statusCode()).isEqualTo(201);
        String id=db.queryForObject("SELECT id FROM post WHERE idempotency_key='CaseKey'",String.class);
        assertThat(request("POST","/posts",1,BODY,"CaseKey").json().get("postId").asText()).isEqualTo(id);
        assertThat(request("POST","/posts",1,BODY.replace("测试帖子100%_","  测试帖子100%_  "),"CaseKey").status()).isEqualTo(200);
        assertThat(request("POST","/posts",1,BODY.replace("12","13"),"CaseKey").code()).isEqualTo("IDEMPOTENCY_CONFLICT");
        assertThat(request("POST","/posts",1,BODY.substring(0,BODY.length()-1)+",\"isAnonymous\":true}","CaseKey").code())
                .isEqualTo("IDEMPOTENCY_CONFLICT");
        assertThat(count("post")).isEqualTo(1);
        assertThat(request("POST","/posts",1,BODY,"casekey").status()).isEqualTo(201);
        assertThat(request("POST","/posts",2,BODY,"CaseKey").status()).isEqualTo(201);
        assertThat(count("post")).isEqualTo(3);
    }

    @Test
    void rejectsUnknownInputAndRevokedSessionsWithoutWriting() throws Exception {
        String id=publish(1,BODY,"x");
        assertThat(request("GET","/posts?pageSize=51",null,null,null).code()).isEqualTo("INVALID_INPUT");
        assertThat(request("GET","/posts?page=0",null,null,null).status()).isEqualTo(400);
        assertThat(request("GET","/me/posts?userId=1",2,null,null).status()).isEqualTo(400);
        assertThat(request("GET","/posts?page=1&page=2",null,null,null).status()).isEqualTo(400);
        assertThat(request("PUT","/posts/"+id+"/like",2,"{\"userId\":\"1\"}",null).status()).isEqualTo(400);
        assertThat(request("DELETE","/posts/"+id,1,"null",null).status()).isEqualTo(400);
        assertThat(request("DELETE","/posts/"+id,2,null,null).status()).isEqualTo(404);
        db.update("UPDATE auth_session SET status='LOGGED_OUT' WHERE user_id=2");
        assertThat(request("PUT","/posts/"+id+"/like",2,null,null).status()).isEqualTo(401);
        assertThat(request("GET","/me/favorites",2,null,null).status()).isEqualTo(401);
        assertThat(request("GET","/posts/"+id,2,null,null).json().get("viewer").isNull()).isTrue();
        db.update("UPDATE auth_session SET expires_at=? WHERE user_id=3",Timestamp.from(Instant.now().minusSeconds(1)));
        assertThat(request("POST","/posts/"+id+"/comments",3,"{\"body\":\"无效会话\"}",null).status()).isEqualTo(401);
        assertThat(count("post_like")).isZero();
        assertThat(count("comment")).isZero();
        assertThat(db.queryForObject("SELECT status FROM post WHERE id=?",String.class,Long.parseLong(id))).isEqualTo("VISIBLE");
    }

    @Test
    void editPreservesSubmissionAndInteractions() throws Exception {
        String id=publish(1,BODY,"edit-key");
        request("PUT","/posts/"+id+"/like",2,null,null);
        request("PUT","/posts/"+id+"/favorite",2,null,null);
        request("POST","/posts/"+id+"/comments",2,"{\"body\":\"历史评论\"}",null);
        var before=db.queryForMap("SELECT author_id,idempotency_key,payload_hash,published_at FROM post WHERE id=?",Long.parseLong(id));
        assertThat(request("PATCH","/posts/"+id,1,"{\"title\":\"更新标题\",\"boardId\":\"13\"}",null).status()).isEqualTo(200);
        assertThat(db.queryForMap("SELECT author_id,idempotency_key,payload_hash,published_at FROM post WHERE id=?",Long.parseLong(id)))
                .isEqualTo(before);
        assertThat(count("post_like")).isEqualTo(1);
        assertThat(count("favorite")).isEqualTo(1);
        assertThat(count("comment")).isEqualTo(1);
        assertThat(request("GET","/posts/"+id,2,null,null).json().get("title").asText()).isEqualTo("更新标题");
        assertThat(request("POST","/posts",1,BODY,"edit-key").status()).isEqualTo(200);
    }

    @Test
    void notificationAndCommentRollBackWhenFailureFollowsBothInserts() throws Exception {
        String id=publish(1,BODY,"x");
        var tx=new TransactionTemplate(transactions);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            interactions.createComment(2,Long.parseLong(id),"评论");
            assertThat(count("comment")).isEqualTo(1);
            assertThat(count("notification")).isEqualTo(1);
            throw new IllegalStateException("simulate failure before commit");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(count("comment")).isZero();
        assertThat(count("notification")).isZero();
    }

    @Test
    void boardDisabledBeforeConcurrentPublish() throws Exception {
        String old=publish(1,BODY,"existing");
        var result=afterLockedWrite(() -> boards.disable(12),
                () -> request("POST","/posts",1,BODY,"new"));
        assertThat(result.code()).isEqualTo("BOARD_UNAVAILABLE");
        assertThat(count("post")).isEqualTo(1);
        assertThat(request("GET","/posts/"+old,null,null,null).status()).isEqualTo(200);
    }

    @Test
    void commentCommittedBeforeConcurrentClose() throws Exception {
        String id=publish(1,BODY,"existing");
        var result=afterLockedWrite(() -> interactions.createComment(2,Long.parseLong(id),"并发评论"),
                () -> request("PUT","/posts/"+id+"/comment-setting",1,"{\"commentsEnabled\":false}",null));
        assertThat(result.status()).isEqualTo(200);
        assertThat(count("comment")).isEqualTo(1);
        assertThat(count("notification")).isEqualTo(1);
        assertThat(request("GET","/posts/"+id,null,null,null).json().get("commentCount").asLong()).isEqualTo(1);
    }

    @Test
    void invalidationBeforeOrAfterCommentCommit() throws Exception {
        for (boolean hide : new boolean[]{false,true}) {
            String id=publish(1,BODY,"invalidate-"+hide);
            Runnable invalidate=() -> {
                if (hide) posts.hide(Long.parseLong(id),3,"原因");
                else posts.delete(1,Long.parseLong(id));
            };
            var result=afterLockedWrite(invalidate,
                    () -> request("POST","/posts/"+id+"/comments",2,"{\"body\":\"迟到\"}",null));
            assertThat(result.code()).isEqualTo("POST_UNAVAILABLE");
            assertThat(count("comment")).isZero();
            assertThat(count("notification")).isZero();
        }
        String id=publish(1,BODY,"comment-first");
        var result=afterLockedWrite(() -> interactions.createComment(2,Long.parseLong(id),"历史评论"),
                () -> request("DELETE","/posts/"+id,1,null,null));
        assertThat(result.status()).isEqualTo(204);
        assertThat(count("comment")).isEqualTo(1);
        assertThat(count("notification")).isEqualTo(1);
        assertThat(request("GET","/posts/"+id,null,null,null).status()).isEqualTo(404);
    }

    @Test
    void conflictForConcurrentDifferentPayloadAndAllHashFields() throws Exception {
        var result=afterLockedWrite(() -> db.queryForObject("SELECT id FROM board WHERE id=12 FOR UPDATE",Long.class),
                () -> {
                    try(var executor=Executors.newVirtualThreadPerTaskExecutor()) {
                        var start=new CountDownLatch(1);
                        var a=executor.submit(() -> { start.await(); return request("POST","/posts",1,BODY,"race"); });
                        var b=executor.submit(() -> { start.await(); return request("POST","/posts",1,BODY.replace("测试正文","不同正文"),"race"); });
                        start.countDown();
                        var first=a.get(5,TimeUnit.SECONDS); var second=b.get(5,TimeUnit.SECONDS);
                        assertThat(java.util.List.of(first.status(),second.status())).containsExactlyInAnyOrder(201,409);
                        var failure=first.status()==409?first:second;
                        assertThat(failure.code()).isEqualTo("IDEMPOTENCY_CONFLICT");
                        return first.status()==201?first:second;
                    }
                });
        assertThat(result.status()).isEqualTo(201);
        assertThat(count("post")).isEqualTo(1);
        String id=publish(2,BODY,"hash");
        for (String changed : java.util.List.of(BODY.replace("测试帖子","不同标题"), BODY.replace("测试正文","不同正文"),
                BODY.replace("12","13"), BODY.substring(0,BODY.length()-1)+",\"isAnonymous\":true}")) {
            assertThat(request("POST","/posts",2,changed,"hash").code()).isEqualTo("IDEMPOTENCY_CONFLICT");
        }
        assertThat(request("POST","/posts",2,BODY.replace("测试帖子100%_","  测试帖子100%_  "),"hash").json().get("postId").asText()).isEqualTo(id);
        assertThat(request("POST","/posts",2,BODY.substring(0,BODY.length()-1)+",\"isAnonymous\":false}","hash").status()).isEqualTo(200);
        assertThat(count("post")).isEqualTo(2);
    }

    @Test
    void boardMigrationAndPublicationOrder() throws Exception {
        String id=publish(1,BODY,"original");
        var denied=afterLockedWrite(() -> boards.disable(13),
                () -> request("PATCH","/posts/"+id,1,"{\"boardId\":\"13\"}",null));
        assertThat(denied.code()).isEqualTo("BOARD_UNAVAILABLE");
        assertThat(db.queryForObject("SELECT board_id FROM post WHERE id=?",Long.class,Long.parseLong(id))).isEqualTo(12L);
        db.update("UPDATE board SET status='ACTIVE' WHERE id=13");
        var tx=new TransactionTemplate(transactions);
        var result=afterLockedWrite(() -> posts.edit(1,Long.parseLong(id),13L,"迁板成功",null),
                () -> { tx.executeWithoutResult(s -> boards.disable(13)); return request("GET","/posts/"+id,null,null,null); });
        assertThat(result.status()).isEqualTo(200);
        assertThat(result.json().get("board").get("id").asText()).isEqualTo("13");
        assertThat(request("GET","/posts?boardId=13",null,null,null).code()).isEqualTo("BOARD_UNAVAILABLE");
        assertThat(request("GET","/posts?q=迁板成功",null,null,null).json().get("items").size()).isEqualTo(1);
        db.update("UPDATE board SET status='ACTIVE' WHERE id=13");
        String published=publish(1,BODY.replace("12","13"),"before-disable");
        tx.executeWithoutResult(s -> boards.disable(13));
        assertThat(request("GET","/posts/"+published,null,null,null).status()).isEqualTo(200);
        assertThat(request("POST","/posts",1,BODY.replace("12","13"),"after-disable").code()).isEqualTo("BOARD_UNAVAILABLE");
        assertThat(count("post")).isEqualTo(2);
    }

    @Test
    void publicationHoldsBoardLockUntilCommitBeforeConcurrentDisable() throws Exception {
        var boardLocked=new CountDownLatch(1);
        var release=new CountDownLatch(1);
        org.mockito.Mockito.doAnswer(invocation -> {
            // Alias is requested inside publication's real transaction, after it locks the board.
            boardLocked.countDown();
            if(!release.await(5,TimeUnit.SECONDS)) throw new IllegalStateException("publish barrier timeout");
            return invocation.callRealMethod();
        }).when(governance).generateAlias();
        var tx=new TransactionTemplate(transactions);
        try(var executor=Executors.newVirtualThreadPerTaskExecutor()) {
            var publish=executor.submit(() -> request("POST","/posts",1,
                    BODY.substring(0,BODY.length()-1)+",\"isAnonymous\":true}","publish-first"));
            try {
                assertThat(boardLocked.await(5,TimeUnit.SECONDS)).isTrue();
                var disableStarted=new CountDownLatch(1);
                var disable=executor.submit(() -> tx.execute(s -> { disableStarted.countDown(); return boards.disable(12); }));
                assertThat(disableStarted.await(5,TimeUnit.SECONDS)).isTrue();
                org.assertj.core.api.Assertions.assertThatThrownBy(() -> disable.get(200,TimeUnit.MILLISECONDS))
                        .isInstanceOf(java.util.concurrent.TimeoutException.class);
                release.countDown();
                var response=publish.get(5,TimeUnit.SECONDS);
                assertThat(response.status()).isEqualTo(201);
                assertThat(disable.get(5,TimeUnit.SECONDS).status()).isEqualTo("DISABLED");
                assertThat(request("GET","/posts/"+response.json().get("postId").asText(),null,null,null).status()).isEqualTo(200);
                assertThat(count("post")).isEqualTo(1);
            } finally { release.countDown(); }
        }
    }

    @Test
    void anonymousProjectionTraceAndNotificationTargetContract() throws Exception {
        String id=publish(1,BODY.substring(0,BODY.length()-1)+",\"isAnonymous\":true}","anonymous");
        long postId=Long.parseLong(id);
        request("PUT","/posts/"+id+"/favorite",2,null,null);
        for (JsonNode author : java.util.List.of(
                request("GET","/posts",null,null,null).json().get("items").get(0).get("author"),
                request("GET","/posts?q=100%25_",2,null,null).json().get("items").get(0).get("author"),
                request("GET","/posts/"+id,2,null,null).json().get("author"),
                request("GET","/me/favorites",2,null,null).json().get("items").get(0).get("post").get("author"))) {
            assertThat(author.get("kind").asText()).isEqualTo("ANONYMOUS");
            assertThat(author.get("displayName").asText()).isNotBlank();
            assertThat(author.size()).isEqualTo(2);
        }
        var comment=request("POST","/posts/"+id+"/comments",2,"{\"body\":\"隐私正文\"}",null);
        assertThat(comment.status()).isEqualTo(201);
        String commentId=comment.json().get("comment").get("id").asText();
        assertThat(db.queryForObject("SELECT user_id FROM notification",Long.class)).isEqualTo(1L);
        assertThat(db.queryForObject("SELECT type FROM notification",String.class)).isEqualTo("COMMENT");
        assertThat(db.queryForObject("SELECT target_type FROM notification",String.class)).isEqualTo("POST");
        assertThat(db.queryForObject("SELECT target_id FROM notification",Long.class)).isEqualTo(postId);
        assertThat(db.queryForObject("SELECT event_id FROM notification",String.class)).isEqualTo(commentId);
        assertThat(db.queryForObject("SELECT summary FROM notification",String.class)).doesNotContain("隐私正文");
        assertThat(posts.batchGetPublicSummaries(java.util.List.of(postId))).containsKey(postId);
        var tx=new TransactionTemplate(transactions);
        tx.executeWithoutResult(s -> { assertThat(posts.getRealAuthor(postId)).isEqualTo(1L); posts.hide(postId,3,"处置理由"); });
        assertThat(posts.batchGetPublicSummaries(java.util.List.of(postId))).isEmpty();
        assertThat(request("GET","/posts/"+id,2,null,null).code()).isEqualTo("POST_UNAVAILABLE");
        assertThat(request("GET","/posts?q=100%25_",2,null,null).json().get("items").size()).isZero();
        for(String action : java.util.List.of("like","favorite","comments")) {
            var response=request(action.equals("comments")?"POST":"PUT","/posts/"+id+"/"+action,3,
                    action.equals("comments")?"{\"body\":\"迟到\"}":null,null);
            assertThat(response.code()).isEqualTo("POST_UNAVAILABLE");
        }
        assertThat(count("comment")).isEqualTo(1);
        assertThat(count("notification")).isEqualTo(1);
        tx.executeWithoutResult(s -> assertThat(posts.getRealAuthor(postId)).isEqualTo(1L));
        request("DELETE","/posts/"+id,1,null,null);
        tx.executeWithoutResult(s -> assertThat(posts.getRealAuthor(postId)).isEqualTo(1L));
    }

    @Test
    void commentFirstThenModerationPreservesCommittedNotification() throws Exception {
        String id=publish(1,BODY,"moderation-race");
        long postId=Long.parseLong(id);
        var tx=new TransactionTemplate(transactions);
        var results=afterLockedWrite(() -> interactions.createComment(2,postId,"已提交评论"), () -> {
            tx.executeWithoutResult(s -> posts.hide(postId,3,"处置理由"));
            return request("GET","/posts/"+id,null,null,null);
        });
        assertThat(results.code()).isEqualTo("POST_UNAVAILABLE");
        assertThat(count("comment")).isEqualTo(1);
        assertThat(count("notification")).isEqualTo(1);
        assertThat(posts.batchGetPublicSummaries(java.util.List.of(postId))).isEmpty();
    }

    @Test
    void accountRestrictionAndGovernanceAdapterContract() throws Exception {
        String id=publish(1,BODY,"author-contract");
        long postId=Long.parseLong(id);
        assertThat(accounts.currentUser("token2")).contains(2L);
        assertThat(accounts.currentUser("invalid-token")).isEmpty();
        assertThat(accounts.namedAuthor(2L)).containsEntry("userId","2").containsEntry("displayName","小乙");
        String old=request("POST","/posts/"+id+"/comments",2,"{\"body\":\"历史评论\"}",null).json().get("comment").get("id").asText();
        insertRestriction(2,"COMMENT");
        assertThat(request("POST","/posts/"+id+"/comments",2,"{\"body\":\"禁止评论\"}",null).code()).isEqualTo("COMMENTING_RESTRICTED");
        assertThat(request("PUT","/posts/"+id+"/comment-setting",3,"{\"commentsEnabled\":false}",null).code()).isEqualTo("POST_UNAVAILABLE");
        assertThat(request("PUT","/posts/"+id+"/comment-setting",1,"{\"commentsEnabled\":false}",null).status()).isEqualTo(200);
        db.update("UPDATE user_restriction SET end_at=? WHERE user_id=2",Timestamp.from(Instant.now().minusSeconds(1)));
        assertThat(request("POST","/posts/"+id+"/comments",2,"{\"body\":\"关闭后评论\"}",null).code()).isEqualTo("COMMENTS_CLOSED");
        assertThat(request("DELETE","/comments/"+old,2,null,null).status()).isEqualTo(200);
        assertThat(count("notification")).isEqualTo(1);
        var tx=new TransactionTemplate(transactions);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> tx.execute(s -> posts.getRealAuthor(postId)))
                .isInstanceOf(community.common.ApiException.class).hasMessageContaining("不是匿名帖");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> tx.execute(s -> posts.getRealAuthor(999999L)))
                .isInstanceOf(community.common.ApiException.class);
        tx.executeWithoutResult(s -> {
            var board=boards.create("联调板块",9);
            var edited=boards.update(Long.parseLong(board.id()),"联调改名",10);
            assertThat(edited.name()).isEqualTo("联调改名");
            assertThat(edited.sortOrder()).isEqualTo(10);
        });
        assertThat(request("GET","/boards",null,null,null).json().toString()).contains("联调改名");
    }

    @Test
    void notificationAdapterReplayAndTargetAvailabilityAfterRead() throws Exception {
        String id=publish(1,BODY,"notification-contract");
        long postId=Long.parseLong(id);
        long commentId=Long.parseLong(request("POST","/posts/"+id+"/comments",2,"{\"body\":\"新评论\"}",null)
                .json().get("comment").get("id").asText());
        db.update("UPDATE notification SET read_at=?",Timestamp.from(Instant.parse("2026-01-01T00:00:00Z")));
        var before=db.queryForMap("SELECT * FROM notification");
        var tx=new TransactionTemplate(transactions);
        tx.executeWithoutResult(s -> notifyComment(commentId,postId));
        assertThat(db.queryForMap("SELECT * FROM notification")).isEqualTo(before);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> tx.executeWithoutResult(s -> notifyComment(commentId,postId+100)))
                .isInstanceOf(org.springframework.dao.DuplicateKeyException.class);
        assertThat(posts.batchGetPublicSummaries(java.util.List.of(postId))).containsKey(postId);
        tx.executeWithoutResult(s -> posts.hide(postId,3,"下架"));
        assertThat(posts.batchGetPublicSummaries(java.util.List.of(postId))).isEmpty();
        assertThat(db.queryForMap("SELECT * FROM notification")).isEqualTo(before);
        assertThat(request("GET","/posts/"+id,null,null,null).status()).isEqualTo(404);
    }

    private void notifyComment(long commentId,long postId) {
        String eventId=Long.toString(commentId);
        String targetId=Long.toString(postId);
        notifications.notify(eventId,"COMMENT",java.util.List.of(1L,1L),"POST",targetId,
                java.util.Map.of("commentId",eventId,"postId",targetId));
    }

    @Test
    void moderationReadAndHideContractsPreserveTerminalStates() throws Exception {
        long postId=Long.parseLong(publish(1,BODY.substring(0,BODY.length()-1)+",\"isAnonymous\":true}","moderation"));
        String path="/posts/"+postId;
        long commentId=request("POST",path+"/comments",2,"{\"body\":\"供核查的评论\"}",null)
                .json().get("comment").get("id").asLong();
        var post=posts.getModerationTarget(postId).orElseThrow();
        assertThat(post.authorId()).isEqualTo(1);
        assertThat(post.anonymous()).isTrue();
        assertThat(post.anonymousAlias()).matches("匿名用户-[A-Z0-9]{4}");
        assertThat(request("GET",path,null,null,null).json().get("author").get("displayName").asText())
                .isEqualTo(post.anonymousAlias());
        var comment=interactions.getModerationTarget(commentId).orElseThrow();
        assertThat(comment.authorId()).isEqualTo(2);
        assertThat(comment.anonymous()).isFalse();
        assertThat(comment.summary()).isEqualTo("供核查的评论");
        assertThat(posts.batchGetModerationTargets(java.util.List.of(postId,postId,999999L))).containsOnlyKeys(postId);
        assertThat(interactions.batchGetModerationTargets(java.util.List.of(commentId,999999L))).containsOnlyKeys(commentId);
        assertThat(interactions.getModerationTarget(999999L)).isEmpty();

        var tx=new TransactionTemplate(transactions);
        tx.executeWithoutResult(s -> {
            assertThat(interactions.hideComment(commentId,3,"初次隐藏")).isEqualTo(new HideResult(HideResult.Status.HIDDEN,true));
            assertThat(interactions.hideComment(commentId,1,"重复隐藏")).isEqualTo(new HideResult(HideResult.Status.HIDDEN,false));
        });
        assertThat(request("GET",path,null,null,null).json().get("commentCount").asInt()).isZero();
        assertThat(interactions.getModerationTarget(commentId).orElseThrow().status()).isEqualTo("HIDDEN");
        assertThat(db.queryForObject("SELECT remove_reason FROM comment WHERE id=?",String.class,commentId)).isEqualTo("初次隐藏");
        request("DELETE","/comments/"+commentId,2,null,null);
        tx.executeWithoutResult(s -> {
            assertThat(interactions.hideComment(commentId,3,"作者撤回优先")).isEqualTo(new HideResult(HideResult.Status.DELETED,false));
            assertThat(interactions.hideComment(999999L,3,"目标缺失")).isEqualTo(new HideResult(HideResult.Status.MISSING,false));
            assertThat(posts.hide(postId,3,"初次下架")).isEqualTo(new HideResult(HideResult.Status.HIDDEN,true));
            assertThat(posts.hide(postId,2,"重复下架")).isEqualTo(new HideResult(HideResult.Status.HIDDEN,false));
            assertThat(posts.hide(999999L,3,"目标缺失")).isEqualTo(new HideResult(HideResult.Status.MISSING,false));
        });
        assertThat(posts.getModerationTarget(postId).orElseThrow().status()).isEqualTo("HIDDEN");
        assertThat(db.queryForObject("SELECT remove_reason FROM post WHERE id=?",String.class,postId)).isEqualTo("初次下架");
        assertThat(posts.batchGetPublicSummaries(java.util.List.of(postId))).isEmpty();
        request("DELETE",path,1,null,null);
        var afterDelete=tx.execute(s -> posts.hide(postId,3,"作者删除优先"));
        assertThat(afterDelete).isEqualTo(new HideResult(HideResult.Status.DELETED,false));
        assertThat(posts.getModerationTarget(postId).orElseThrow().summary()).isNull();
        assertThat(interactions.getModerationTarget(commentId).orElseThrow().summary()).isNull();
    }

    @Test
    void adminBoardPageIncludesDisabledWithoutChangingPublicBoards() throws Exception {
        var firstPage=boards.listAdminBoards(null,new Paging(1,2));
        assertThat(firstPage.items()).extracting(community.post.BoardAdminService.BoardState::id).containsExactly("12","13");
        assertThat(firstPage.hasNext()).isTrue();
        var secondPage=boards.listAdminBoards(null,new Paging(2,2));
        assertThat(secondPage.items()).extracting(community.post.BoardAdminService.BoardState::id).containsExactly("14");
        assertThat(secondPage.hasNext()).isFalse();
        assertThat(boards.listAdminBoards("DISABLED",new Paging(1,20)).items()).isEqualTo(secondPage.items());
        assertThat(request("GET","/boards",null,null,null).json().get("items").size()).isEqualTo(2);
    }

    @Test
    void selfCommentSendsOneNotificationAndPayloadIsChecked() throws Exception {
        long postId=Long.parseLong(publish(1,BODY,"self-comment"));
        var response=request("POST","/posts/"+postId+"/comments",1,"{\"body\":\"只显示安全摘要\"}",null);
        assertThat(response.status()).isEqualTo(201);
        String commentId=response.json().get("comment").get("id").asText();
        assertThat(db.queryForObject("SELECT user_id FROM notification",Long.class)).isEqualTo(1L);
        assertThat(db.queryForObject("SELECT event_id FROM notification",String.class)).isEqualTo(commentId);
        assertThat(db.queryForObject("SELECT summary FROM notification",String.class)).isEqualTo("你的帖子有新评论");
        var tx=new TransactionTemplate(transactions);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> tx.executeWithoutResult(s ->
                notifications.notify(commentId,"COMMENT",java.util.List.of(1L),"POST",Long.toString(postId),
                        java.util.Map.of("commentId",commentId,"postId",Long.toString(postId),"body","私密正文"))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(count("notification")).isEqualTo(1);
    }

    @Test
    void deletionBlocksAllNewInteractionsAndRetainsHistory() throws Exception {
        String id=publish(1,BODY,"deleted-contract");
        request("PUT","/posts/"+id+"/like",2,null,null);
        request("PUT","/posts/"+id+"/favorite",2,null,null);
        request("POST","/posts/"+id+"/comments",2,"{\"body\":\"历史评论\"}",null);
        assertThat(request("DELETE","/posts/"+id,1,null,null).status()).isEqualTo(204);
        assertThat(request("DELETE","/posts/"+id,1,null,null).status()).isEqualTo(204);
        assertThat(request("GET","/posts/"+id+"?commentPage=2",null,null,null).code()).isEqualTo("POST_UNAVAILABLE");
        assertThat(request("GET","/posts?q=100%25_",null,null,null).json().get("items").size()).isZero();
        assertThat(request("PUT","/posts/"+id+"/like",3,null,null).code()).isEqualTo("POST_UNAVAILABLE");
        assertThat(request("PUT","/posts/"+id+"/favorite",3,null,null).code()).isEqualTo("POST_UNAVAILABLE");
        assertThat(request("POST","/posts/"+id+"/comments",3,"{\"body\":\"失效\"}",null).code()).isEqualTo("POST_UNAVAILABLE");
        assertThat(count("post_like")).isEqualTo(1);
        assertThat(count("favorite")).isEqualTo(1);
        assertThat(count("comment")).isEqualTo(1);
        assertThat(count("notification")).isEqualTo(1);
    }

    private Response afterLockedWrite(Runnable write,java.util.concurrent.Callable<Response> request) throws Exception {
        var written=new CountDownLatch(1);
        var release=new CountDownLatch(1);
        var started=new CountDownLatch(1);
        try(var executor=Executors.newVirtualThreadPerTaskExecutor()) {
            var first=executor.submit(() -> new TransactionTemplate(transactions).executeWithoutResult(status -> {
                write.run();
                written.countDown();
                try {
                    if(!release.await(5,TimeUnit.SECONDS)) throw new IllegalStateException("commit barrier timeout");
                } catch(InterruptedException error) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(error);
                }
            }));
            try {
                assertThat(written.await(5,TimeUnit.SECONDS)).isTrue();
                var second=executor.submit(() -> { started.countDown(); return request.call(); });
                assertThat(started.await(5,TimeUnit.SECONDS)).isTrue();
                org.assertj.core.api.Assertions.assertThatThrownBy(() -> second.get(200,TimeUnit.MILLISECONDS))
                        .isInstanceOf(java.util.concurrent.TimeoutException.class);
                release.countDown();
                first.get(5,TimeUnit.SECONDS);
                return second.get(5,TimeUnit.SECONDS);
            } finally { release.countDown(); }
        }
    }

    private void insertRestriction(long user,String type) {
        db.update("INSERT INTO user_restriction VALUES(?,?,'ACTIVE',?,NULL)",user,type,
                Timestamp.from(Instant.now().minusSeconds(60)));
    }

    private boolean usingMysql() {
        return MYSQL_URL!=null&&!MYSQL_URL.isBlank();
    }

    private String publish(int actor,String body,String key) throws Exception {
        var response=request("POST","/posts",actor,body,key);
        assertThat(response.status()).isEqualTo(201);
        return response.json().get("postId").asText();
    }

    private long count(String table) {
        return db.queryForObject("SELECT COUNT(*) FROM "+table,Long.class);
    }

    record Response(int status,JsonNode json) {
        String code() { return json.get("code").asText(); }
    }

    private Response request(String method,String path,Integer actor,String body,String key) throws Exception {
        var builder=HttpRequest.newBuilder(URI.create("http://localhost:"+port+"/api"+path))
                .header("Origin","http://localhost:5173");
        if(actor!=null) builder.header("Cookie","community_session=token"+actor);
        if(body!=null) builder.header("Content-Type","application/json");
        if(key!=null) builder.header("Idempotency-Key",key);
        var response=CLIENT.send(builder.method(method,body==null?HttpRequest.BodyPublishers.noBody():
                HttpRequest.BodyPublishers.ofString(body)).build(),HttpResponse.BodyHandlers.ofString());
        return new Response(response.statusCode(),response.body().isEmpty()?null:JSON.readTree(response.body()));
    }
}
