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
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import community.post.BoardAdminService;
import community.post.PostService;
import community.interaction.InteractionService;
import community.governance.RestrictionService;

import javax.sql.DataSource;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.Executors;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
        "spring.datasource.url=jdbc:h2:mem:forum;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa","spring.datasource.password=","spring.flyway.enabled=false",
        "spring.datasource.hikari.maximum-pool-size=4",
        "community.allowed-origins=http://localhost:5173"
})
class ForumHttpTest {
    private static final JsonMapper JSON=JsonMapper.builder().build();
    private static final String BODY="{\"boardId\":\"12\",\"title\":\"测试帖子100%_\",\"body\":\"测试正文\"}";
    private static final HttpClient CLIENT=HttpClient.newHttpClient();
    @LocalServerPort int port;
    @Autowired JdbcTemplate db;
    @Autowired JdbcClient jdbc;
    @Autowired DataSource dataSource;
    @Autowired PlatformTransactionManager transactions;
    @Autowired BoardAdminService boards;
    @Autowired PostService posts;
    @Autowired InteractionService interactions;
    @Autowired RestrictionService restrictions;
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
        var disabledBoard=request("POST","/posts",1,BODY.replace("12","14"),"x");
        assertThat(disabledBoard.status()).isEqualTo(409);
        assertThat(disabledBoard.code()).isEqualTo("BOARD_UNAVAILABLE");
        assertThat(count("post")).isZero();
        insertRestriction(1,"POST");
        var restrictedPost=request("POST","/posts",1,BODY,"x");
        assertThat(restrictedPost.status()).isEqualTo(403);
        assertThat(restrictedPost.code()).isEqualTo("POSTING_RESTRICTED");
        assertThat(restrictedPost.json().get("message").asText()).isEqualTo("当前账号不可发帖");
        assertThat(restrictedPost.json().toString()).doesNotContain("测试限制");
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
        var restrictedComment=request("POST","/posts/"+id+"/comments",2,"{\"body\":\"评论\"}",null);
        assertThat(restrictedComment.status()).isEqualTo(403);
        assertThat(restrictedComment.code()).isEqualTo("COMMENTING_RESTRICTED");
        assertThat(restrictedComment.json().get("message").asText()).isEqualTo("当前账号不可评论");
        assertThat(restrictedComment.json().toString()).doesNotContain("测试限制");
        assertThat(count("comment")).isZero();
        assertThat(count("notification")).isZero();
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
        var afterDisable=request("POST","/posts",1,BODY,"new");
        assertThat(afterDisable.status()).isEqualTo(409);
        assertThat(afterDisable.code()).isEqualTo("BOARD_UNAVAILABLE");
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
        assertThat(result.status()).isEqualTo(409);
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
        assertThat(denied.status()).isEqualTo(409);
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
        var afterDisable=request("POST","/posts",1,BODY.replace("12","13"),"after-disable");
        assertThat(afterDisable.status()).isEqualTo(409);
        assertThat(afterDisable.code()).isEqualTo("BOARD_UNAVAILABLE");
        assertThat(count("post")).isEqualTo(2);
        var titleOnly=request("PATCH","/posts/"+published,1,"{\"title\":\"仅改标题\"}",null);
        assertThat(titleOnly.status()).isEqualTo(200);
        assertThat(titleOnly.json().get("board").get("id").asText()).isEqualTo("13");
        assertThat(db.queryForObject("SELECT board_id FROM post WHERE id=?",Long.class,Long.parseLong(published)))
                .isEqualTo(13L);
        assertThat(request("GET","/posts?q=仅改标题",null,null,null).json().get("items").size()).isEqualTo(1);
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
        var named=JSON.readTree("{\"kind\":\"NAMED\",\"userId\":\"2\",\"displayName\":\"小乙\"}");
        assertThat(comment.json().get("comment").get("author")).isEqualTo(named);
        assertThat(request("GET","/posts/"+id,null,null,null).json().get("comments").get("items").get(0).get("author")).isEqualTo(named);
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
        var commentDenied=request("POST","/posts/"+id+"/comments",2,"{\"body\":\"禁止评论\"}",null);
        assertThat(commentDenied.status()).isEqualTo(403);
        assertThat(commentDenied.code()).isEqualTo("COMMENTING_RESTRICTED");
        assertThat(commentDenied.json().get("message").asText()).isEqualTo("当前账号不可评论");
        assertThat(commentDenied.json().toString()).doesNotContain("测试限制");
        assertThat(count("comment")).isEqualTo(1);
        assertThat(request("PUT","/posts/"+id+"/comment-setting",3,"{\"commentsEnabled\":false}",null).code()).isEqualTo("POST_UNAVAILABLE");
        assertThat(request("PUT","/posts/"+id+"/comment-setting",1,"{\"commentsEnabled\":false}",null).status()).isEqualTo(200);
        db.update("UPDATE user_restriction SET end_at=? WHERE user_id=2",Timestamp.from(Instant.now().minusSeconds(1)));
        assertThat(request("POST","/posts/"+id+"/comments",2,"{\"body\":\"关闭后评论\"}",null).code()).isEqualTo("COMMENTS_CLOSED");
        assertThat(db.queryForObject("SELECT status FROM user_restriction WHERE user_id=2",String.class))
                .isEqualTo("EXPIRED");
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

    @Test
    void restrictionWindowLazyExpiryAndPostingGate() throws Exception {
        Instant now=Instant.now();
        db.update("""
                INSERT INTO user_restriction(user_id,type,reason,start_at,end_at,status,created_by)
                VALUES(2,'POST','未来限制',?,?,'ACTIVE',1)
                """,Timestamp.from(now.plusSeconds(3600)),Timestamp.from(now.plusSeconds(7200)));
        assertThat(restrictions.currentRestriction(2L,"POST")).isEmpty();
        assertThat(request("POST","/posts",2,BODY,"future-allowed").status()).isEqualTo(201);

        db.update("""
                INSERT INTO user_restriction(user_id,type,reason,start_at,end_at,status,created_by)
                VALUES(3,'POST','已过期限制',?,?,'ACTIVE',1)
                """,Timestamp.from(now.minusSeconds(120)),Timestamp.from(now.minusSeconds(60)));
        var expiredDisabled=request("POST","/posts",3,BODY.replace("\"12\"","\"14\""),"expired-disabled-board");
        assertThat(expiredDisabled.status()).isEqualTo(409);
        assertThat(expiredDisabled.code()).isEqualTo("BOARD_UNAVAILABLE");
        assertThat(db.queryForObject("SELECT status FROM user_restriction WHERE user_id=3",String.class))
                .isEqualTo("EXPIRED");
        assertThat(request("POST","/posts",3,BODY,"expired-allowed").status()).isEqualTo(201);

        db.update("""
                INSERT INTO user_restriction(user_id,type,reason,start_at,end_at,status,created_by)
                VALUES(1,'POST','当前限制',?,?,'ACTIVE',1)
                """,Timestamp.from(now.minusSeconds(60)),Timestamp.from(now.plusSeconds(3600)));
        var current=restrictions.currentRestriction(1L,"POST").orElseThrow();
        assertThat(current.type()).isEqualTo("POST");
        assertThat(current.reason()).isEqualTo("当前限制");
        assertThat(current.startAt()).isBeforeOrEqualTo(now);
        assertThat(current.endAt()).isAfter(now);
        long before=count("post");
        var restricted=request("POST","/posts",1,BODY,"restricted");
        assertThat(restricted.status()).isEqualTo(403);
        assertThat(restricted.code()).isEqualTo("POSTING_RESTRICTED");
        assertThat(restricted.json().get("message").asText()).isEqualTo("当前账号不可发帖");
        assertThat(count("post")).isEqualTo(before);

        assertThat(governance.generateAlias()).matches("匿名用户-[A-Z0-9]{4}");
        assertThat(governance.projectAnonymousAuthor("匿名用户-ABCD"))
                .containsOnlyKeys("kind","displayName").containsEntry("kind","ANONYMOUS");

        db.update("UPDATE user_restriction SET end_at=? WHERE user_id=1",Timestamp.from(now.minusSeconds(1)));
        assertThat(restrictions.currentRestriction(1L,"POST")).isEmpty();
        assertThat(db.queryForObject("SELECT status FROM user_restriction WHERE user_id=1",String.class))
                .isEqualTo("EXPIRED");
        assertThat(request("POST","/posts",1,BODY,"after-expiry").status()).isEqualTo(201);
    }

    @Test
    void restrictedUserReplaysOriginalSubmission() throws Exception {
        var created=request("POST","/posts",2,BODY,"old-key");
        assertThat(created.status()).isEqualTo(201);
        String id=created.json().get("postId").asText();
        insertRestriction(2,"POST");
        long before=count("post");

        var rejected=request("POST","/posts",2,BODY.replace("测试帖子100%_","受限新帖"),"new-key");
        assertThat(rejected.status()).isEqualTo(403);
        assertThat(rejected.code()).isEqualTo("POSTING_RESTRICTED");
        assertThat(rejected.json().get("message").asText()).isEqualTo("当前账号不可发帖");
        assertThat(rejected.json().toString()).doesNotContain("测试限制");
        var anonymous=request("POST","/posts",2,
                BODY.substring(0,BODY.length()-1)+",\"isAnonymous\":true}","anonymous-key");
        assertThat(anonymous.status()).isEqualTo(403);
        assertThat(anonymous.code()).isEqualTo("POSTING_RESTRICTED");
        assertThat(count("post")).isEqualTo(before);

        var replay=request("POST","/posts",2,BODY,"old-key");
        assertThat(replay.status()).isEqualTo(200);
        assertThat(replay.json().get("postId").asText()).isEqualTo(id);
        var conflict=request("POST","/posts",2,BODY.replace("测试正文","改动正文"),"old-key");
        assertThat(conflict.status()).isEqualTo(409);
        assertThat(conflict.code()).isEqualTo("IDEMPOTENCY_CONFLICT");
        assertThat(count("post")).isEqualTo(before);

        var guest=request("POST","/posts",null,BODY,"guest-key");
        assertThat(guest.status()).isEqualTo(401);
        assertThat(guest.code()).isEqualTo("AUTH_REQUIRED");
        assertThat(count("post")).isEqualTo(before);
    }

    @Test
    void restrictionTypeIsolationPermanentAndProjectionEdge() throws Exception {
        String postId=publish(1,BODY,"base");
        Instant now=Instant.now();
        db.update("""
                INSERT INTO user_restriction(user_id,type,reason,start_at,end_at,status,created_by)
                VALUES(2,'POST','永久限制',?,NULL,'ACTIVE',1)
                """,Timestamp.from(now.minusSeconds(60)));
        var permanent=restrictions.currentRestriction(2L,"POST").orElseThrow();
        assertThat(permanent.endAt()).isNull();
        assertThat(request("POST","/posts",2,BODY,"blocked").code()).isEqualTo("POSTING_RESTRICTED");
        assertThat(request("POST","/posts/"+postId+"/comments",2,"{\"body\":\"POST限制下可评论\"}",null).status())
                .isEqualTo(201);

        db.update("""
                INSERT INTO user_restriction(user_id,type,reason,start_at,end_at,status,created_by)
                VALUES(3,'COMMENT','评论限制',?,?,'ACTIVE',1)
                """,Timestamp.from(now.minusSeconds(60)),Timestamp.from(now.plusSeconds(3600)));
        long commentsBefore=count("comment");
        var commentRestricted=request("POST","/posts/"+postId+"/comments",3,"{\"body\":\"被拒评论\"}",null);
        assertThat(commentRestricted.status()).isEqualTo(403);
        assertThat(commentRestricted.code()).isEqualTo("COMMENTING_RESTRICTED");
        assertThat(commentRestricted.json().get("message").asText()).isEqualTo("当前账号不可评论");
        assertThat(commentRestricted.json().toString()).doesNotContain("评论限制");
        assertThat(count("comment")).isEqualTo(commentsBefore);
        assertThat(request("POST","/posts",3,BODY,"comment-only-allowed").status()).isEqualTo(201);

        assertThat(governance.projectAnonymousAuthor(null).get("displayName")).isEqualTo("匿名用户");
        assertThat(governance.projectAnonymousAuthor("   ").get("displayName")).isEqualTo("匿名用户");
        assertThat(governance.projectAnonymousAuthor("匿名用户-ABCD"))
                .containsOnlyKeys("kind","displayName").containsEntry("kind","ANONYMOUS");
    }

    @Test
    void lazyExpiryOnlyTouchesTargetActiveRows() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> restrictions.currentRestriction(1L,"post"))
                .isInstanceOf(IllegalArgumentException.class);
        Instant now=Instant.now();
        db.update("""
                INSERT INTO user_restriction(user_id,type,reason,start_at,end_at,status,created_by)
                VALUES(1,'POST','到期目标',?,?,'ACTIVE',1)
                """,Timestamp.from(now.minusSeconds(120)),Timestamp.from(now.minusSeconds(60)));
        db.update("""
                INSERT INTO user_restriction(user_id,type,reason,start_at,end_at,status,created_by)
                VALUES(1,'COMMENT','未来评论限制',?,?,'ACTIVE',1)
                """,Timestamp.from(now.plusSeconds(3600)),Timestamp.from(now.plusSeconds(7200)));
        db.update("""
                INSERT INTO user_restriction(user_id,type,reason,start_at,end_at,status,created_by)
                VALUES(2,'POST','其他用户到期',?,?,'ACTIVE',1)
                """,Timestamp.from(now.minusSeconds(120)),Timestamp.from(now.minusSeconds(60)));
        db.update("""
                INSERT INTO user_restriction(user_id,type,reason,start_at,end_at,status,created_by,revoked_at,revoked_by)
                VALUES(3,'POST','已撤销',?,?,'REVOKED',1,?,1)
                """,Timestamp.from(now.minusSeconds(120)),Timestamp.from(now.minusSeconds(60)),
                Timestamp.from(now.minusSeconds(30)));

        assertThat(restrictions.activeRestriction(1L,"POST")).isEmpty();
        assertThat(statusOf(1,"POST")).isEqualTo("ACTIVE");
        assertThat(restrictions.currentRestriction(1L,"POST")).isEmpty();
        assertThat(statusOf(1,"POST")).isEqualTo("EXPIRED");
        assertThat(statusOf(1,"COMMENT")).isEqualTo("ACTIVE");
        assertThat(statusOf(2,"POST")).isEqualTo("ACTIVE");
        assertThat(statusOf(3,"POST")).isEqualTo("REVOKED");

        assertThat(restrictions.currentRestriction(2L,"POST")).isEmpty();
        assertThat(statusOf(2,"POST")).isEqualTo("EXPIRED");
        assertThat(restrictions.currentRestriction(1L,"COMMENT")).isEmpty();
        assertThat(statusOf(1,"COMMENT")).isEqualTo("ACTIVE");
        assertThat(restrictions.currentRestriction(3L,"POST")).isEmpty();
        assertThat(statusOf(3,"POST")).isEqualTo("REVOKED");
    }

    @Test
    void restrictionWindowBoundariesWithFixedClock() {
        Instant at=Instant.parse("2026-06-01T00:00:00Z");
        var fixed=new RestrictionService(jdbc,Clock.fixed(at,ZoneOffset.UTC));
        db.update("""
                INSERT INTO user_restriction(user_id,type,reason,start_at,end_at,status,created_by)
                VALUES(1,'POST','起点等于当前',?,?,'ACTIVE',1)
                """,Timestamp.from(at),Timestamp.from(at.plusSeconds(3600)));
        assertThat(fixed.currentRestriction(1L,"POST")).isPresent();

        db.update("""
                INSERT INTO user_restriction(user_id,type,reason,start_at,end_at,status,created_by)
                VALUES(2,'POST','尚未生效',?,?,'ACTIVE',1)
                """,Timestamp.from(at.plusSeconds(1)),Timestamp.from(at.plusSeconds(3600)));
        assertThat(fixed.currentRestriction(2L,"POST")).isEmpty();
        assertThat(statusOf(2,"POST")).isEqualTo("ACTIVE");

        db.update("""
                INSERT INTO user_restriction(user_id,type,reason,start_at,end_at,status,created_by)
                VALUES(3,'POST','终点等于当前',?,?,'ACTIVE',1)
                """,Timestamp.from(at.minusSeconds(3600)),Timestamp.from(at));
        assertThat(fixed.currentRestriction(3L,"POST")).isEmpty();
        assertThat(statusOf(3,"POST")).isEqualTo("EXPIRED");

        db.update("""
                INSERT INTO user_restriction(user_id,type,reason,start_at,end_at,status,created_by)
                VALUES(3,'COMMENT','终点晚一秒',?,?,'ACTIVE',1)
                """,Timestamp.from(at.minusSeconds(3600)),Timestamp.from(at.plusSeconds(1)));
        assertThat(fixed.currentRestriction(3L,"COMMENT")).isPresent();
    }

    @Test
    void expiredRestrictionsDoNotExhaustConnectionPoolUnderConcurrency() throws Exception {
        Instant now=Instant.now();
        int users=12;
        for (int i=0;i<users;i++) {
            long id=4+i;
            db.update("INSERT INTO user_account(id,nickname) VALUES(?,?)",id,"并发"+id);
            db.update("INSERT INTO auth_session(user_id,token_digest,status,expires_at) VALUES(?,?,'ACTIVE',?)",
                    id,Digests.sha256("token"+id),Timestamp.from(now.plusSeconds(3600)));
            db.update("""
                    INSERT INTO user_restriction(user_id,type,reason,start_at,end_at,status,created_by)
                    VALUES(?,'POST','并发过期',?,?,'ACTIVE',1)
                    """,id,Timestamp.from(now.minusSeconds(120)),Timestamp.from(now.minusSeconds(60)));
        }
        var start=new CountDownLatch(1);
        try (var executor=Executors.newVirtualThreadPerTaskExecutor()) {
            var tasks=new java.util.ArrayList<java.util.concurrent.Future<Response>>();
            for (int i=0;i<users;i++) {
                int index=i;
                tasks.add(executor.submit(() -> {
                    start.await();
                    return request("POST","/posts",4+index,BODY,"expired-"+index);
                }));
            }
            start.countDown();
            for (var task : tasks) {
                assertThat(task.get(15,TimeUnit.SECONDS).status()).isEqualTo(201);
            }
        }
        assertThat(count("post")).isEqualTo(users);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM user_restriction WHERE status='EXPIRED'",Long.class))
                .isEqualTo(users);
    }

    private void governance() throws Exception { testsupport.ForumFixtures.governance(db,usingMysql()); }

    private String publishAnonymous() throws Exception {
        return publish(1,BODY.substring(0,BODY.length()-1)+",\"isAnonymous\":true}","trace");
    }

    private static final String TRACE_REASON="{\"reason\":\"  核查举报  \"}";

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings={"匿名用户-AB12","匿名用户-CD34"})
    void anonymousPairsKeepOnlyTheirAssignedAlias(String second) throws Exception {
        String first="匿名用户-AB12";
        org.mockito.Mockito.doReturn(first,second).when(governance).generateAlias();
        String body=BODY.substring(0,BODY.length()-1)+",\"isAnonymous\":true}";
        String a=publish(1,body,"pair-a"), b=publish(1,body,"pair-b");
        var expected=java.util.Map.of(a,first,b,second);
        assertThat(request("PUT","/posts/"+a+"/favorite",2,null,null).status()).isEqualTo(200);
        for (Integer viewer : new Integer[]{null,1,2,3}) {
            for (String url : java.util.List.of("/posts","/posts?q=100")) {
                var items=request("GET",url,viewer,null,null).json().get("items");
                assertThat(items.size()).isEqualTo(2);
                var seen=new java.util.HashSet<String>();
                for (var item:items) {
                    String id=item.get("id").asText();
                    seen.add(id);
                    assertAlias(item,expected.get(id));
                }
                assertThat(seen).containsExactlyInAnyOrder(a,b);
            }
            for (String id:expected.keySet()) {
                var detail=request("GET","/posts/"+id,viewer,null,null).json();
                assertAlias(detail,expected.get(id));
                if (viewer==null) assertThat(detail.get("viewer").isNull()).isTrue();
                else assertThat(detail.get("viewer").get("isAuthor").asBoolean()).isEqualTo(viewer==1);
            }
        }
        assertAlias(request("GET","/me/favorites",2,null,null).json().get("items").get(0).get("post"),first);
    }

    private void assertAlias(JsonNode post,String alias) {
        assertThat(post.get("author")).isEqualTo(JSON.valueToTree(java.util.Map.of("kind","ANONYMOUS","displayName",alias)));
        assertThat(post.has("authorId") || post.has("userId") || post.has("email")).isFalse();
    }

    @Test
    void traceRequiresPermissionOriginReasonAndAnonymousPost() throws Exception {
        governance();
        String path="/admin/posts/"+publishAnonymous()+"/trace-anonymous";
        var guest=request("POST",path,null,TRACE_REASON,null);
        assertThat(guest.status()).isEqualTo(401);
        assertThat(guest.code()).isEqualTo("AUTH_REQUIRED");
        assertThat(guest.cacheControl()).isEqualTo("private, no-store");
        var ordinary=request("POST",path,2,TRACE_REASON,null);
        assertThat(ordinary.status()).isEqualTo(403);
        assertThat(ordinary.code()).isEqualTo("PERMISSION_DENIED");
        var foreign=HttpRequest.newBuilder(URI.create("http://localhost:"+port+"/api"+path))
                .header("Origin","https://invalid.example").header("Cookie","community_session=token3")
                .header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(TRACE_REASON)).build();
        var rejected=CLIENT.send(foreign,HttpResponse.BodyHandlers.ofString());
        assertThat(rejected.statusCode()).isEqualTo(403);
        assertThat(JSON.readTree(rejected.body()).get("code").asText()).isEqualTo("INVALID_ORIGIN");
        for (String input : java.util.List.of("{}","{\"reason\":\"  \"}","{\"reason\":1}",
                "{\"reason\":\"ok\",\"extra\":1}","{\"reason\":\""+"字".repeat(501)+"\"}",
                "{\"reason\":\""+"😀".repeat(501)+"\"}")) {
            var denied=request("POST",path,3,input,null);
            assertThat(denied.status()).isEqualTo(400);
            assertThat(denied.code()).isEqualTo("INVALID_INPUT");
        }
        for (String bad : java.util.List.of("abc","0","-1","9".repeat(25))) {
            var malformed=request("POST","/admin/posts/"+bad+"/trace-anonymous",3,TRACE_REASON,null);
            assertThat(malformed.status()).isEqualTo(400);
            assertThat(malformed.code()).isEqualTo("INVALID_INPUT");
        }
        var empty=request("POST",path,3,"",null);
        assertThat(empty.status()).isEqualTo(400);
        assertThat(empty.code()).isEqualTo("INVALID_INPUT");
        assertThat(empty.cacheControl()).isEqualTo("private, no-store");
        String named=publish(1,BODY,"named");
        var invalid=request("POST","/admin/posts/"+named+"/trace-anonymous",3,TRACE_REASON,null);
        assertThat(invalid.status()).isEqualTo(400);
        assertThat(invalid.code()).isEqualTo("POST_NOT_ANONYMOUS");
        assertThat(invalid.json().get("message").asText()).isEqualTo("该帖子不是匿名帖");
        var absent=request("POST","/admin/posts/999999/trace-anonymous",3,TRACE_REASON,null);
        assertThat(absent.cacheControl()).isEqualTo("private, no-store");
        assertThat(absent.status()).isEqualTo(404);
        assertThat(absent.code()).isEqualTo("POST_UNAVAILABLE");
        assertThat(count("admin_audit_log")).isZero();
        assertThat(request("POST",path,3,TRACE_REASON,null).status()).isEqualTo(200);
        db.update("DELETE FROM role_permission WHERE permission_id IN (SELECT id FROM permission WHERE code='anonymous:trace')");
        var revoked=request("POST",path,3,TRACE_REASON,null);
        assertThat(revoked.status()).isEqualTo(403);
        assertThat(revoked.code()).isEqualTo("PERMISSION_DENIED");
        assertThat(revoked.cacheControl()).isEqualTo("private, no-store");
        assertThat(count("admin_audit_log")).isOne();
    }

    @Test
    void traceAuditsEachDisclosureAndPreservesAnonymity() throws Exception {
        governance();
        String id=publishAnonymous();
        String path="/admin/posts/"+id+"/trace-anonymous";
        var alias=request("GET","/posts/"+id,null,null,null).json().get("author");
        request("PUT","/posts/"+id+"/favorite",2,null,null);
        String audit=assertSuccessfulTrace(path,id);
        // MySQL counts Unicode characters; H2 VARCHAR counts UTF-16 units.
        String boundary=(usingMysql() ? "😀" : "字").repeat(500);
        assertThat(checkTrace(request("POST",path,3,JSON.writeValueAsString(java.util.Map.of("reason",boundary)),null),id,boundary))
                .isNotEqualTo(audit);
        assertThat(alias.get("kind").asText()).isEqualTo("ANONYMOUS");
        assertThat(alias.size()).isEqualTo(2);
        assertThat(request("GET","/posts/"+id,null,null,null).json().get("author")).isEqualTo(alias);
        assertThat(request("GET","/posts",null,null,null).json().get("items").get(0).get("author")).isEqualTo(alias);
        assertThat(request("GET","/me/favorites",2,null,null).json().get("items").get(0).get("post").get("author")).isEqualTo(alias);
        new TransactionTemplate(transactions).executeWithoutResult(s -> posts.hide(Long.parseLong(id),3,"下架"));
        assertThat(db.queryForObject("SELECT status FROM post WHERE id=?",String.class,id)).isEqualTo("HIDDEN");
        assertSuccessfulTrace(path,id);
        assertThat(request("DELETE","/posts/"+id,1,null,null).status()).isEqualTo(204);
        assertThat(db.queryForObject("SELECT status FROM post WHERE id=?",String.class,id)).isEqualTo("DELETED");
        assertSuccessfulTrace(path,id);
        assertThat(count("admin_audit_log WHERE action='TRACE_ANONYMOUS'")).isEqualTo(4);
    }

    private String assertSuccessfulTrace(String path,String id) throws Exception {
        return checkTrace(request("POST",path,3,TRACE_REASON,null),id,"核查举报");
    }

    private String checkTrace(Response result,String id,String reason) throws Exception {
        assertThat(result.status()).isEqualTo(200);
        assertThat(result.cacheControl()).isEqualTo("private, no-store");
        assertThat(result.json().size()).isEqualTo(3);
        assertThat(result.json().get("postId").asText()).isEqualTo(id);
        assertThat(result.json().get("author")).isEqualTo(JSON.readTree("{\"userId\":\"1\",\"nickname\":\"小甲\"}"));
        String audit=result.json().get("auditId").asText();
        String extra=db.queryForObject("""
                SELECT extra_json FROM admin_audit_log WHERE id=? AND operator_id=3 AND action='TRACE_ANONYMOUS'
                AND target_type='POST' AND target_id=? AND reason=? AND created_at IS NOT NULL
                """,String.class,audit,id,reason);
        var metadata=JSON.readTree(extra);
        if (!usingMysql() && metadata.isString()) metadata=JSON.readTree(metadata.asText());
        assertThat(metadata).isEqualTo(JSON.readTree("{\"postId\":\""+id+"\",\"fields\":[\"userId\",\"nickname\"]}"));
        return audit;
    }

    @Test
    void traceConcurrentRequestsHaveDistinctAudits() throws Exception {
        governance();
        String id=publishAnonymous();
        String path="/admin/posts/"+id+"/trace-anonymous";
        try (var pool=Executors.newVirtualThreadPerTaskExecutor()) {
            var start=new java.util.concurrent.CyclicBarrier(2);
            java.util.concurrent.Callable<Response> trace=()->{
                start.await(5,TimeUnit.SECONDS);
                return request("POST",path,3,TRACE_REASON,null);
            };
            var a=pool.submit(trace);
            var b=pool.submit(trace);
            assertThat(checkTrace(a.get(15,TimeUnit.SECONDS),id,"核查举报"))
                    .isNotEqualTo(checkTrace(b.get(15,TimeUnit.SECONDS),id,"核查举报"));
        }
        assertThat(count("admin_audit_log")).isEqualTo(2);
    }

    @Test
    void traceAuditFailureDisclosesNothing() throws Exception {
        governance();
        String id=publishAnonymous();
        String path="/admin/posts/"+id+"/trace-anonymous";
        String alias=db.queryForObject("SELECT anonymous_alias FROM post WHERE id=?",String.class,id);
        assertThat(request("PUT","/posts/"+id+"/favorite",2,null,null).status()).isEqualTo(200);
        db.execute("ALTER TABLE admin_audit_log ADD CONSTRAINT trace_fault CHECK (action<>'TRACE_ANONYMOUS')");
        var failed=request("POST",path,3,TRACE_REASON,null);
        assertThat(failed.cacheControl()).isEqualTo("private, no-store");
        assertThat(failed.status()).isEqualTo(503);
        assertThat(failed.code()).isEqualTo("SERVICE_UNAVAILABLE");
        assertThat(failed.json()).isEqualTo(JSON.readTree("{\"code\":\"SERVICE_UNAVAILABLE\",\"message\":\"操作未完成，请稍后重试\"}"));
        assertThat(count("admin_audit_log")).isZero();
        var detail=request("GET","/posts/"+id,null,null,null).json();
        assertAlias(detail,alias);
        for (String url:java.util.List.of("/posts","/posts?q=100"))
            assertAlias(request("GET",url,null,null,null).json().get("items").get(0),alias);
        assertAlias(request("GET","/me/favorites",2,null,null).json().get("items").get(0).get("post"),alias);
        db.execute("ALTER TABLE admin_audit_log DROP CONSTRAINT trace_fault");
        assertSuccessfulTrace(path,id);
        assertThat(count("admin_audit_log")).isOne();
    }

    private static final String REMOVE="{\"action\":\"CONTENT_REMOVED\",\"reason\":\"违规\",\"conclusion\":\"已下架\"}";

    @Test
    void governanceReportRollbackAndRevocation() throws Exception {
        governance();
        String post=publish(1,BODY,"report");
        String body="{\"targetType\":\"POST\",\"targetId\":\""+post+"\",\"reason\":\"SPAM\"}";
        assertThat(request("POST","/reports",1,body,null).status()).isEqualTo(400);
        var first=request("POST","/reports",2,body,null);
        assertThat(first.status()).isEqualTo(201);
        String id=first.json().get("reportId").asText();
        assertThat(request("POST","/reports",2,body,null).json().get("duplicate").asBoolean()).isTrue();
        assertThat(request("GET","/me/reports/"+id,1,null,null).status()).isEqualTo(404);
        assertThat(request("GET","/admin/reports",2,null,null).status()).isEqualTo(403);
        assertThat(request("GET","/admin/reports",3,null,null).json().get("items").size()).isEqualTo(1);
        String path="/admin/reports/"+id+"/handle";
        db.execute("ALTER TABLE notification ADD CONSTRAINT fault CHECK (type<>'REPORT_RESULT')");
        assertThat(request("POST",path,3,REMOVE,null).status()).isEqualTo(503);
        assertThat(count("admin_audit_log")).isZero();
        assertThat(request("GET","/posts/"+post,null,null,null).status()).isEqualTo(200);
        db.execute("ALTER TABLE notification DROP CONSTRAINT fault");
        db.update("DELETE FROM user_role");
        assertThat(request("POST",path,3,REMOVE,null).status()).isEqualTo(403);
        db.update("INSERT INTO user_role VALUES(3,1)");
        assertThat(request("POST",path,3,REMOVE,null).status()).isEqualTo(200);
        assertThat(request("POST",path,3,REMOVE,null).status()).isEqualTo(409);
        assertThat(count("admin_audit_log")).isEqualTo(2);
        assertThat(count("notification")).isOne();
        assertThat(request("GET","/posts/"+post,null,null,null).status()).isEqualTo(404);
        assertThat(request("GET","/posts?q=100",null,null,null).json().get("items").size()).isZero();
        assertThat(request("GET","/me/reports/"+id,2,null,null).json().get("status").asText()).isEqualTo("UPHELD");
    }

    @Test
    void governanceRestrictionsAndBoards() throws Exception {
        governance();
        String body="{\"type\":\"POST\",\"reason\":\"刷屏\"}";
        String path="/admin/users/1/restrictions";
        var limit=request("POST",path,3,body,null);
        assertThat(limit.status()).isEqualTo(201);
        assertThat(request("POST",path,3,body,null).status()).isEqualTo(409);
        assertThat(request("POST","/posts",1,BODY,"blocked").code()).isEqualTo("POSTING_RESTRICTED");
        assertThat(request("GET","/me/restrictions/current",1,null,null).json().get("items").size()).isOne();
        String revoke=path+"/"+limit.json().get("restrictionId").asText()+"/revoke";
        String reason="{\"reason\":\"调整\"}";
        assertThat(request("POST",revoke,3,reason,null).status()).isEqualTo(200);
        String post=publish(1,BODY,"allowed");
        assertThat(request("POST","/admin/boards/12/disable",3,reason,null).status()).isEqualTo(200);
        assertThat(request("POST","/posts",1,BODY,"disabled").status()).isNotEqualTo(201);
        assertThat(request("GET","/posts/"+post,null,null,null).status()).isEqualTo(200);
        assertThat(request("GET","/admin/audit-logs",3,null,null).json().get("items").size()).isEqualTo(3);
    }

    @Test
    void governanceConcurrentCommentReports() throws Exception {
        governance();
        String post=publish(1,BODY,"comment");
        String comment=request("POST","/posts/"+post+"/comments",2,"{\"body\":\"评论\"}",null)
                .json().get("comment").get("id").asText();
        String body="{\"targetType\":\"COMMENT\",\"targetId\":\""+comment+"\",\"reason\":\"ABUSE\"}";
        try (var pool=Executors.newFixedThreadPool(2)) {
            var a=pool.submit(()->request("POST","/reports",1,body,null));
            var b=pool.submit(()->request("POST","/reports",1,body,null));
            assertThat(java.util.List.of(a.get().status(),b.get().status())).containsExactlyInAnyOrder(200,201);
            assertThat(count("report")).isOne();
            String path="/admin/reports/"+a.get().json().get("reportId").asText()+"/handle";
            var c=pool.submit(()->request("POST",path,3,REMOVE,null));
            var d=pool.submit(()->request("POST",path,3,REMOVE,null));
            assertThat(java.util.List.of(c.get().status(),d.get().status())).containsExactlyInAnyOrder(200,409);
        }
        assertThat(count("admin_audit_log")).isEqualTo(2);
        assertThat(request("GET","/posts/"+post,null,null,null).json().get("commentCount").asInt()).isZero();
    }

    @Test
    void governanceAuditFaultAndRestrictionRollback() throws Exception {
        governance();
        String board="{\"name\":\"活动\",\"sortOrder\":4,\"reason\":\"分类\"}";
        db.execute("ALTER TABLE admin_audit_log ADD CONSTRAINT audit_fault CHECK (action<>'BOARD_CREATE')");
        assertThat(request("POST","/admin/boards",3,board,null).status()).isEqualTo(503);
        assertThat(count("board")).isEqualTo(3);
        db.execute("ALTER TABLE admin_audit_log DROP CONSTRAINT audit_fault");
        var created=request("POST","/admin/boards",3,board,null);
        assertThat(created.status()).isEqualTo(201);
        String url="/admin/boards/"+created.json().get("boardId").asText();
        assertThat(request("PATCH",url,3,board.replace("活动","互助"),null).status()).isEqualTo(200);
        String path="/admin/users/2/restrictions";
        var result=request("POST",path,3,"{\"type\":\"COMMENT\",\"reason\":\"刷屏\"}",null);
        assertThat(result.status()).isEqualTo(201);
        db.execute("ALTER TABLE notification ADD CONSTRAINT restore_fault CHECK (type<>'ACCOUNT_RESTORED')");
        String revoke=path+"/"+result.json().get("restrictionId").asText()+"/revoke";
        assertThat(request("POST",revoke,3,"{\"reason\":\"复查\"}",null).status()).isEqualTo(503);
        assertThat(statusOf(2,"COMMENT")).isEqualTo("ACTIVE");
        assertThat(count("admin_audit_log")).isEqualTo(3);
        assertThat(count("notification")).isOne();
    }

    @Test
    void notificationOwnershipReadAndVisibility() throws Exception {
        String post=publish(1,BODY,"n1");
        var response=request("POST","/posts/"+post+"/comments",2,"{\"body\":\"不能泄露正文\"}",null);
        assertThat(response.status()).isEqualTo(201);
        String base="/me/notifications";
        assertThat(request("GET",base,null,null,null).status()).isEqualTo(401);
        for (String q:java.util.List.of("?page=0","?pageSize=51","?userId=1","?page=1&page=2","?page="))
            assertThat(request("GET",base+q,1,null,null).status()).isEqualTo(400);
        assertThat(request("GET",base,2,null,null).json().get("items").size()).isZero();
        var item=request("GET",base,1,null,null).json().get("items").get(0);
        assertThat(item.toString()).doesNotContain("不能泄露正文","targetId","eventId","userId");
        assertThat(item.get("isRead").asBoolean()).isFalse();
        String url=base+"/"+item.get("id").asText();
        assertThat(request("POST",url+"/read",2,null,null).code()).isEqualTo("NOTIFICATION_UNAVAILABLE");
        assertThat(request("GET",url+"/target",2,null,null).code()).isEqualTo("NOTIFICATION_UNAVAILABLE");
        assertThat(request("POST",url+"/read",1,"{}",null).status()).isEqualTo(400);
        assertThat(request("GET",url+"/target",1,null,null).json().get("targetId").asText()).isEqualTo(post);
        assertThat(count("notification WHERE read_at IS NOT NULL")).isZero();
        try (var pool=Executors.newFixedThreadPool(2)) {
            var a=pool.submit(()->request("POST",url+"/read",1,null,null));
            var b=pool.submit(()->request("POST",url+"/read",1,null,null));
            assertThat(a.get().status()).isEqualTo(200);
            assertThat(a.get().json()).isEqualTo(b.get().json());
            assertThat(a.get().json().get("isRead").asBoolean()).isTrue();
        }
        new TransactionTemplate(transactions).executeWithoutResult(s->posts.hide(Long.parseLong(post),3,"下架"));
        var hidden=request("GET",url+"/target",1,null,null);
        assertThat(hidden.code()).isEqualTo("TARGET_UNAVAILABLE");
        assertThat(hidden.json().has("targetId")).isFalse();
        assertThat(count("notification WHERE read_at IS NOT NULL")).isOne();
    }

    @Test
    void notificationReplayAndIndependentRecipients() throws Exception {
        var tx=new TransactionTemplate(transactions);
        Runnable replay=()->tx.executeWithoutResult(s->notifications.notify("dispute:89:RESOLVED","TASK_PROGRESS",
                java.util.List.of(2L,1L,2L),"ERRAND","88",java.util.Map.of("taskId","88","eventKind","DISPUTE_RESOLVED")));
        try (var pool=Executors.newFixedThreadPool(2)) {
            var a=pool.submit(replay);
            var b=pool.submit(replay);
            a.get(10,TimeUnit.SECONDS);
            b.get(10,TimeUnit.SECONDS);
        }
        assertThat(count("notification")).isEqualTo(2);
        var id=db.queryForObject("SELECT id FROM notification WHERE user_id=1",Long.class);
        assertThat(request("POST","/me/notifications/"+id+"/read",1,null,null).status()).isEqualTo(200);
        replay.run();
        assertThat(count("notification")).isEqualTo(2);
        assertThat(count("notification WHERE user_id=2 AND read_at IS NULL")).isOne();
        assertThat(count("notification WHERE user_id=1 AND read_at IS NOT NULL")).isOne();
    }

    @Test
    void governanceConcurrentReportsAndAdminTargetView() throws Exception {
        governance();
        String anonymous=BODY.substring(0,BODY.length()-1)+",\"isAnonymous\":true}";
        String post=publish(1,anonymous,"report-race");
        String body="{\"targetType\":\"POST\",\"targetId\":\""+post+"\",\"reason\":\"SPAM\"}";
        try (var pool=Executors.newFixedThreadPool(2)) {
            var a=pool.submit(()->request("POST","/reports",2,body,null));
            var b=pool.submit(()->request("POST","/reports",3,body,null));
            assertThat(a.get().status()).isEqualTo(201);
            assertThat(b.get().status()).isEqualTo(201);
        }
        assertThat(count("report")).isEqualTo(2);
        String reportId=db.queryForObject("SELECT id FROM report WHERE reporter_id=2",String.class);
        var mine=request("GET","/me/reports/"+reportId,2,null,null).json().get("target");
        assertThat(mine.get("summary").asText()).isEqualTo("测试帖子100%_");
        assertThat(mine.has("status")).isFalse();
        assertThat(mine.has("anonymous")).isFalse();
        assertThat(mine.has("anonymousAlias")).isFalse();
        var admin=request("GET","/admin/reports/"+reportId,3,null,null).json();
        assertThat(admin.get("reporterId").asText()).isEqualTo("2");
        var target=admin.get("target");
        assertThat(target.get("status").asText()).isEqualTo("VISIBLE");
        assertThat(target.get("available").asBoolean()).isTrue();
        assertThat(target.get("anonymous").asBoolean()).isTrue();
        assertThat(target.get("anonymousAlias").asText()).startsWith("匿名用户-");

        assertThat(request("POST","/admin/reports/"+reportId+"/handle",3,REMOVE,null).status()).isEqualTo(200);
        var hidden=request("GET","/admin/reports/"+reportId,3,null,null).json().get("target");
        assertThat(hidden.get("status").asText()).isEqualTo("HIDDEN");
        assertThat(hidden.get("available").asBoolean()).isTrue();
        assertThat(hidden.get("summary").asText()).isEqualTo("测试帖子100%_");
        var hiddenMine=request("GET","/me/reports/"+reportId,2,null,null).json().get("target");
        assertThat(hiddenMine.get("available").asBoolean()).isFalse();
        assertThat(hiddenMine.get("summary").asText()).isEqualTo("内容已不可见");

        String deletedPost=publish(1,BODY,"deleted-target");
        String deletedBody="{\"targetType\":\"POST\",\"targetId\":\""+deletedPost+"\",\"reason\":\"ABUSE\"}";
        String deletedReportId=request("POST","/reports",2,deletedBody,null).json().get("reportId").asText();
        assertThat(request("DELETE","/posts/"+deletedPost,1,null,null).status()).isEqualTo(204);
        var deleted=request("GET","/admin/reports/"+deletedReportId,3,null,null).json().get("target");
        assertThat(deleted.get("status").asText()).isEqualTo("DELETED");
        assertThat(deleted.get("available").asBoolean()).isFalse();
        assertThat(deleted.get("summary").asText()).isEqualTo("内容已不可见");
        assertThat(deleted.get("anonymous").asBoolean()).isFalse();
        assertThat(deleted.get("anonymousAlias").isNull()).isTrue();

        db.update("INSERT INTO report(reporter_id,target_type,target_id,reason,created_at) VALUES(3,'POST',999999,'SPAM',?)",
                Timestamp.from(Instant.now()));
        String missingId=db.queryForObject("SELECT id FROM report WHERE reporter_id=3 AND target_id=999999",String.class);
        var missing=request("GET","/admin/reports/"+missingId,3,null,null).json().get("target");
        assertThat(missing.get("status").asText()).isEqualTo("DELETED");
        assertThat(missing.get("available").asBoolean()).isFalse();
        assertThat(missing.get("summary").asText()).isEqualTo("内容已不可见");
        assertThat(missing.get("anonymous").asBoolean()).isFalse();
        assertThat(missing.get("anonymousAlias").isNull()).isTrue();
    }

    @Test
    void governanceConcurrentRestrictionsAndReactivation() throws Exception {
        governance();
        String path="/admin/users/1/restrictions";
        String body="{\"type\":\"POST\",\"reason\":\"并发\"}";
        try (var pool=Executors.newFixedThreadPool(2)) {
            var a=pool.submit(()->request("POST",path,3,body,null));
            var b=pool.submit(()->request("POST",path,3,body,null));
            var replies=java.util.List.of(a.get(),b.get());
            assertThat(replies.stream().map(Response::status).sorted().toList()).containsExactly(201,409);
            assertThat(replies.stream().filter(r->r.status()==409).findFirst().orElseThrow().code())
                    .isEqualTo("RESTRICTION_ALREADY_ACTIVE");
        }
        assertThat(count("user_restriction WHERE user_id=1 AND active_type='POST'")).isOne();
        assertThat(count("admin_audit_log WHERE action='ACCOUNT_LIMIT'")).isOne();
        assertThat(count("notification WHERE user_id=1 AND type='ACCOUNT_RESTRICTED'")).isOne();
        long key=db.queryForObject("SELECT id FROM user_restriction WHERE user_id=1 AND active_type='POST'",Long.class);
        assertThat(request("POST",path+"/"+key+"/revoke",3,"{\"reason\":\"复查\"}",null).status()).isEqualTo(200);
        var again=request("POST",path,3,body,null);
        assertThat(again.status()).isEqualTo(201);
        assertThat(count("user_restriction WHERE user_id=1")).isEqualTo(2);
        assertThat(count("user_restriction WHERE user_id=1 AND active_type='POST'")).isOne();
    }

    @Test
    void notificationTargetOwnershipAndPrivateCache() throws Exception {
        governance();
        String post=publish(1,BODY,"notice");
        String reportBody="{\"targetType\":\"POST\",\"targetId\":\""+post+"\",\"reason\":\"SPAM\"}";
        String reportId=request("POST","/reports",2,reportBody,null).json().get("reportId").asText();
        assertThat(request("POST","/admin/reports/"+reportId+"/handle",3,REMOVE,null).status()).isEqualTo(200);
        var limited=request("POST","/admin/users/2/restrictions",3,"{\"type\":\"POST\",\"reason\":\"刷屏\"}",null);
        assertThat(limited.status()).isEqualTo(201);
        String restrictionId=limited.json().get("restrictionId").asText();

        String reportNotice=db.queryForObject("SELECT id FROM notification WHERE user_id=2 AND type='REPORT_RESULT'",String.class);
        String restrictionNotice=db.queryForObject("SELECT id FROM notification WHERE user_id=2 AND type='ACCOUNT_RESTRICTED'",String.class);
        assertThat(request("GET","/me/notifications/"+reportNotice+"/target",2,null,null).json().get("targetType").asText())
                .isEqualTo("REPORT");
        assertThat(request("GET","/me/notifications/"+restrictionNotice+"/target",2,null,null).json().get("targetId").asText())
                .isEqualTo(restrictionId);

        long otherReport=insertNotification(1,"REPORT_RESULT","report-other","REPORT",reportId);
        assertThat(request("GET","/me/notifications/"+otherReport+"/target",1,null,null).code()).isEqualTo("TARGET_UNAVAILABLE");
        long otherRestriction=insertNotification(1,"ACCOUNT_RESTRICTED","restriction-other","RESTRICTION",restrictionId);
        assertThat(request("GET","/me/notifications/"+otherRestriction+"/target",1,null,null).code()).isEqualTo("TARGET_UNAVAILABLE");

        long missingErrand=insertNotification(1,"TASK_PROGRESS","errand-missing","ERRAND","55");
        assertThat(request("GET","/me/notifications/"+missingErrand+"/target",1,null,null).code()).isEqualTo("TARGET_UNAVAILABLE");
        long missingContact=insertNotification(1,"CONTACT_REQUEST","contact-missing","CONTACT_REQUEST","7");
        assertThat(request("GET","/me/notifications/"+missingContact+"/target",1,null,null).code()).isEqualTo("TARGET_UNAVAILABLE");

        testsupport.ErrandFixtures.install(dataSource,usingMysql());
        try {
            db.update("""
                    INSERT INTO errand_task(id,publisher_id,summary,content,reward_cents,request_key,payload_hash,
                      status,deadline_at,created_at)
                    VALUES(55,2,'取快递','帮取快递',500,'key55',REPEAT('a',64),'OPEN',?,?)
                    """,Timestamp.from(Instant.now().plusSeconds(3600)),Timestamp.from(Instant.now()));
            long errandNotice=insertNotification(1,"TASK_PROGRESS","errand-ready","ERRAND","55");
            var errand=request("GET","/me/notifications/"+errandNotice+"/target",1,null,null);
            assertThat(errand.status()).isEqualTo(200);
            assertThat(errand.json().get("targetType").asText()).isEqualTo("ERRAND");
        } finally {
            for (String table:java.util.List.of("errand_audit","errand_confirmation","errand_permission",
                    "dispute_handling_record","dispute_message","task_dispute","cancellation_request","errand_task"))
                db.execute("DROP TABLE IF EXISTS "+table);
        }

        assertThat(request("GET","/me/notifications",1,null,null).cacheControl()).isEqualTo("private, no-store");
        assertThat(request("GET","/me/notifications",null,null,null).cacheControl()).isEqualTo("private, no-store");
        assertThat(request("GET","/me/reports/"+reportId,2,null,null).cacheControl()).isEqualTo("private, no-store");
        assertThat(request("GET","/me/permissions",1,null,null).cacheControl()).isEqualTo("private, no-store");
        assertThat(request("GET","/admin/reports",3,null,null).cacheControl()).isEqualTo("private, no-store");
        assertThat(request("GET","/admin/reports",2,null,null).cacheControl()).isEqualTo("private, no-store");
        for (String path:java.util.List.of("/boards","/posts")) {
            var publicResponse=request("GET",path,null,null,null);
            assertThat(publicResponse.status()).isEqualTo(200);
            assertThat(publicResponse.cacheControl()==null?"":publicResponse.cacheControl()).doesNotContain("private");
        }
    }

    @Test
    void notificationConcurrentReplayThreeCallers() throws Exception {
        var tx=new TransactionTemplate(transactions);
        int callers=3;
        var start=new CountDownLatch(1);
        try (var pool=Executors.newFixedThreadPool(callers)) {
            var tasks=new java.util.ArrayList<java.util.concurrent.Future<?>>();
            for (int i=0;i<callers;i++) {
                tasks.add(pool.submit(() -> {
                    start.await();
                    tx.executeWithoutResult(s->notifications.notify("dispute:89:RESOLVED","TASK_PROGRESS",
                            java.util.List.of(2L,1L),"ERRAND","88",
                            java.util.Map.of("taskId","88","eventKind","DISPUTE_RESOLVED")));
                    return null;
                }));
            }
            start.countDown();
            for (var task:tasks) task.get(20,TimeUnit.SECONDS);
        }
        assertThat(count("notification")).isEqualTo(2);
        assertThat(count("notification WHERE user_id=1")).isOne();
        assertThat(count("notification WHERE user_id=2")).isOne();
    }

    private long insertNotification(long user,String type,String event,String targetType,String targetId) {
        db.update("""
                INSERT INTO notification(user_id,type,event_id,title,summary,target_type,target_id,created_at)
                VALUES(?,?,?,?,?,?,?,?)
                """,user,type,event,"测试通知","测试摘要",targetType,Long.parseLong(targetId),Timestamp.from(Instant.now()));
        return db.queryForObject("SELECT id FROM notification WHERE user_id=? AND event_id=?",Long.class,user,event);
    }

    @Test
    void duplicateRestrictionRollsBackExpiryBeforeRechecking() throws Exception {
        governance();
        insertRestriction(1,"COMMENT");
        db.update("UPDATE user_restriction SET end_at=? WHERE user_id=1",
                Timestamp.from(Instant.now().minusSeconds(10)));
        insertRestriction(1,"POST");
        String path="/admin/users/1/restrictions";
        String body="{\"type\":\"POST\",\"reason\":\"重复限制\"}";
        var result=request("POST",path,3,body,null);
        assertThat(result.status()).isEqualTo(409);
        assertThat(result.code()).isEqualTo("RESTRICTION_ALREADY_ACTIVE");
        // prepare() updated this expired row before the failed INSERT. Its change must roll back.
        assertThat(statusOf(1,"COMMENT")).isEqualTo("ACTIVE");
        assertThat(count("admin_audit_log")).isZero();
        assertThat(count("notification")).isZero();
    }

    @Test
    void unrelatedUniqueKeysAreNotBusinessDuplicates() throws Exception {
        governance();
        db.execute("CREATE UNIQUE INDEX test_reason ON user_restriction(reason)");
        insertRestriction(2,"POST");
        var result=request("POST","/admin/users/1/restrictions",3,
                "{\"type\":\"POST\",\"reason\":\"测试限制\"}",null);
        assertThat(result.status()).isEqualTo(503);
        assertThat(count("user_restriction WHERE user_id=1")).isZero();
        String post=publish(1,BODY,"unique-conflict");
        db.execute("CREATE UNIQUE INDEX test_report_reason ON report(reason)");
        String report="{\"targetType\":\"POST\",\"targetId\":\""+post+"\",\"reason\":\"SPAM\"}";
        assertThat(request("POST","/reports",2,report,null).status()).isEqualTo(201);
        assertThat(request("POST","/reports",3,report,null).status()).isEqualTo(503);
        assertThat(count("report")).isOne();
    }

    private String statusOf(long user,String type) {
        return db.queryForObject("SELECT status FROM user_restriction WHERE user_id=? AND type=?",
                String.class,user,type);
    }

    private void insertRestriction(long user,String type) {
        db.update("""
                INSERT INTO user_restriction(user_id,type,reason,start_at,end_at,status,created_by)
                VALUES(?,?,?,?,NULL,'ACTIVE',1)
                """,user,type,"测试限制",Timestamp.from(Instant.now().minusSeconds(60)));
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

    record Response(int status,JsonNode json,String cacheControl) {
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
        return new Response(response.statusCode(),response.body().isEmpty()?null:JSON.readTree(response.body()),
                response.headers().firstValue("cache-control").orElse(null));
    }
}
