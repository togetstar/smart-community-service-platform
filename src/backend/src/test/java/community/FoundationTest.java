package community;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "app.allowed-origins=http://localhost:5173")
@ActiveProfiles("test")
class FoundationTest {
    @LocalServerPort int port;
    @Autowired Flyway flyway;
    @Autowired org.springframework.jdbc.core.JdbcTemplate db;
    @Autowired community.integration.ForumPorts.Governance governance;
    @Autowired community.post.PostService posts;
    @Autowired org.springframework.transaction.PlatformTransactionManager transactions;
    @org.springframework.beans.factory.annotation.Value("${forum.expected-governance:}")
    String expectedGovernance;
    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void migrationCanRunAgainAndOnlyActiveBoardsArePublic() throws Exception {
        assertThat(flyway.migrate().migrationsExecuted).isZero();
        assertThat(db.queryForObject("SELECT COUNT(*) FROM permission WHERE code='anonymous:trace'", Long.class)).isOne();
        try (var client = HttpClient.newHttpClient()) {
            var response = get(client,"/boards");
            assertThat(response.statusCode()).isEqualTo(200);
            var items = json.readTree(response.body()).get("items");
            assertThat(items.size()).isEqualTo(2);
            assertThat(items.get(0).get("id").asText()).isEqualTo("12");
            assertThat(items.get(1).get("id").asText()).isEqualTo("13");
            var posts = get(client,"/posts");
            assertThat(posts.statusCode()).isEqualTo(200);
            assertThat(json.readTree(posts.body()).get("items").size()).isZero();
            var denied = client.send(HttpRequest.newBuilder(url("/posts"))
                .header("Content-Type","application/json").header("Idempotency-Key","guest-test")
                .POST(HttpRequest.BodyPublishers.ofString("{\"boardId\":\"12\",\"title\":\"guest\",\"body\":\"test\"}")).build(),
                HttpResponse.BodyHandlers.ofString());
            assertThat(denied.statusCode()).isEqualTo(401);
            assertThat(json.readTree(denied.body()).get("code").asText()).isEqualTo("AUTH_REQUIRED");
            var unknown = get(client,"/not-implemented");
            assertThat(unknown.statusCode()).isEqualTo(404);
        }
    }

    @Test
    void migratedSchemaSupportsPublishingInteractionsAndInvalidFavorites() throws Exception {
        String token = java.util.UUID.randomUUID().toString();
        long actor;
        try (var client = HttpClient.newHttpClient()) {
            db.update("""
                    INSERT INTO user_account(email,verified_at,rules_confirmed_at,opened_at,password_hash,
                    password_created_at,nickname,bio,profile_updated_at)
                    VALUES(?,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6),UTC_TIMESTAMP(6),'test-only',
                    UTC_TIMESTAMP(6),'迁移验收用户','',UTC_TIMESTAMP(6))
                    """, token + "@example.invalid");
            actor = db.queryForObject("SELECT id FROM user_account WHERE email=?",Long.class,token+"@example.invalid");
            try {
                db.update("""
                        INSERT INTO auth_session(user_id,token_digest,status,created_at,expires_at)
                        VALUES(?,?,'ACTIVE',UTC_TIMESTAMP(6),DATE_ADD(UTC_TIMESTAMP(6),INTERVAL 1 HOUR))
                        """,actor,community.common.Digests.sha256(token));
                String body = "{\"boardId\":\"12\",\"title\":\"迁移验收\",\"body\":\"持久化正文\",\"isAnonymous\":true}";
                var created = write(client,"POST","/posts",token,token,body);
                assertThat(created.statusCode()).isEqualTo(201);
                String id = json.readTree(created.body()).get("postId").asText();
                String path = "/posts/"+id;
                assertThat(write(client,"POST","/posts",token,token,body).statusCode()).isEqualTo(200);
                assertThat(write(client,"POST","/posts",token,token,body.replace("持久化正文","变更正文")).statusCode()).isEqualTo(409);
                assertThat(json.readTree(get(client,path).body()).get("author").has("userId")).isFalse();
                assertThat(write(client,"PUT",path+"/like",token,null,null).statusCode()).isEqualTo(200);
                assertThat(write(client,"PUT",path+"/favorite",token,null,null).statusCode()).isEqualTo(200);
                assertThat(write(client,"PUT",path+"/favorite",token,null,null).statusCode()).isEqualTo(200);
                assertThat(db.queryForObject("SELECT COUNT(*) FROM favorite WHERE post_id=?",Long.class,id)).isEqualTo(1);
                var comment = write(client,"POST",path+"/comments",token,null,"{\"body\":\"迁移评论\"}");
                assertThat(comment.statusCode()).isEqualTo(201);
                assertThat(db.queryForObject("SELECT COUNT(*) FROM notification WHERE user_id=?",Long.class,actor)).isEqualTo(1);
                assertThat(write(client,"PUT",path+"/comment-setting",token,null,"{\"commentsEnabled\":false}").statusCode()).isEqualTo(200);
                assertThat(write(client,"POST",path+"/comments",token,null,"{\"body\":\"关闭后评论\"}").statusCode()).isEqualTo(409);
                assertThat(write(client,"PATCH",path,token,null,"{\"title\":\"编辑保留互动\"}").statusCode()).isEqualTo(200);
                assertThat(json.readTree(get(client,path).body()).get("commentCount").asInt()).isEqualTo(1);
                assertThat(write(client,"DELETE",path,token,null,null).statusCode()).isEqualTo(204);
                assertThat(get(client,path).statusCode()).isEqualTo(404);
                var favorites = write(client,"GET","/me/favorites",token,null,null);
                var item = json.readTree(favorites.body()).get("items").get(0);
                assertThat(item.get("available").asBoolean()).isFalse();
                assertThat(item.get("post").isNull()).isTrue();
                assertThat(write(client,"DELETE",path+"/favorite",token,null,null).statusCode()).isEqualTo(200);
                assertThat(db.queryForObject("SELECT COUNT(*) FROM favorite WHERE user_id=?",Long.class,actor)).isZero();
                db.update("UPDATE auth_session SET status='LOGGED_OUT',invalidated_at=UTC_TIMESTAMP(6) WHERE user_id=?",actor);
                assertThat(write(client,"POST","/posts",token,token,body).statusCode()).isEqualTo(401);
            } finally {
                db.update("DELETE FROM notification WHERE user_id=?",actor);
                db.update("DELETE FROM favorite WHERE user_id=?",actor);
                db.update("DELETE FROM post_like WHERE user_id=?",actor);
                db.update("DELETE FROM comment WHERE author_id=?",actor);
                db.update("DELETE FROM post WHERE author_id=?",actor);
                db.update("DELETE FROM auth_session WHERE user_id=?",actor);
                db.update("DELETE FROM user_account WHERE id=?",actor);
            }
        }
    }

    @Test
    void migratedSchemaSupportsGovernanceAndCrossAccountInteractionContracts() throws Exception {
        // The same contract runs on main's adapter and on an isolated integration with the M4 PR.
        if (!expectedGovernance.isBlank()) {
            assertThat(governance.getClass().getName()).isEqualTo(expectedGovernance);
        }
        var actors = new java.util.ArrayList<Long>();
        String ownerToken = java.util.UUID.randomUUID().toString();
        String readerToken = java.util.UUID.randomUUID().toString();
        String privateReason = "internal-restriction-" + ownerToken;
        try (var client = HttpClient.newHttpClient()) {
            long owner = createActor(ownerToken, actors);
            long reader = createActor(readerToken, actors);
            String body = "{\"boardId\":\"12\",\"title\":\"跨模块验收\",\"body\":\"正文\",\"isAnonymous\":true}";
            var created = write(client,"POST","/posts",ownerToken,ownerToken,body);
            assertThat(created.statusCode()).isEqualTo(201);
            String id = json.readTree(created.body()).get("postId").asText();
            String path = "/posts/" + id;

            db.update("""
                    INSERT INTO user_restriction(user_id,type,reason,start_at,end_at,status,created_by)
                    VALUES(?,'POST',?,DATE_SUB(UTC_TIMESTAMP(6),INTERVAL 1 HOUR),NULL,'ACTIVE',?),
                          (?,'COMMENT',?,DATE_SUB(UTC_TIMESTAMP(6),INTERVAL 1 HOUR),NULL,'ACTIVE',?)
                    """,owner,privateReason,owner,reader,privateReason,owner);
            var replay = write(client,"POST","/posts",ownerToken,ownerToken,body);
            assertThat(replay.statusCode()).isEqualTo(200);
            assertThat(json.readTree(replay.body()).get("postId").asText()).isEqualTo(id);
            assertThat(write(client,"POST","/posts",ownerToken,ownerToken,body.replace("正文","修改正文"))
                    .statusCode()).isEqualTo(409);
            var deniedPost = write(client,"POST","/posts",ownerToken,ownerToken + "-new",body);
            assertThat(deniedPost.statusCode()).isEqualTo(403);
            assertThat(json.readTree(deniedPost.body()).get("code").asText()).isEqualTo("POSTING_RESTRICTED");
            assertThat(deniedPost.body()).doesNotContain(privateReason);
            var deniedComment = write(client,"POST",path + "/comments",readerToken,null,"{\"body\":\"受限评论\"}");
            assertThat(deniedComment.statusCode()).isEqualTo(403);
            assertThat(json.readTree(deniedComment.body()).get("code").asText()).isEqualTo("COMMENTING_RESTRICTED");
            assertThat(deniedComment.body()).doesNotContain(privateReason);
            assertThat(db.queryForObject("SELECT COUNT(*) FROM comment WHERE post_id=?",Long.class,id)).isZero();

            db.update("""
                    UPDATE user_restriction SET start_at=DATE_SUB(UTC_TIMESTAMP(6),INTERVAL 2 HOUR),
                    end_at=DATE_SUB(UTC_TIMESTAMP(6),INTERVAL 1 HOUR) WHERE created_by=?
                    """,owner);
            var comment = write(client,"POST",path + "/comments",readerToken,null,"{\"body\":\"他人评论正文\"}");
            assertThat(comment.statusCode()).isEqualTo(201);
            String commentId = json.readTree(comment.body()).get("comment").get("id").asText();
            var notification = db.queryForMap("SELECT user_id,type,event_id,target_type,target_id,summary FROM notification WHERE user_id=?",owner);
            assertThat(((Number) notification.get("user_id")).longValue()).isEqualTo(owner);
            assertThat(notification.get("type")).isEqualTo("COMMENT");
            assertThat(notification.get("event_id")).isEqualTo(commentId);
            assertThat(notification.get("target_type")).isEqualTo("POST");
            assertThat(((Number) notification.get("target_id")).longValue()).isEqualTo(Long.parseLong(id));
            assertThat(notification.get("summary").toString()).doesNotContain("他人评论正文",privateReason);
            assertThat(db.queryForObject("SELECT COUNT(*) FROM notification WHERE user_id=?",Long.class,reader)).isZero();

            assertThat(write(client,"PUT",path + "/favorite",readerToken,null,null).statusCode()).isEqualTo(200);
            assertThat(write(client,"PUT",path + "/favorite",readerToken,null,null).statusCode()).isEqualTo(200);
            var favorite = json.readTree(write(client,"GET","/me/favorites",readerToken,null,null).body()).get("items").get(0);
            var author = favorite.get("post").get("author");
            assertThat(author.size()).isEqualTo(2);
            assertThat(author.get("kind").asText()).isEqualTo("ANONYMOUS");
            assertThat(author.has("userId")).isFalse();
            assertThat(author.get("displayName").asText()).matches("匿名用户-[A-Z0-9]{4}");
            assertThat(db.queryForObject("SELECT COUNT(*) FROM favorite WHERE post_id=?",Long.class,id)).isEqualTo(1);
            assertThat(json.readTree(write(client,"GET","/me/favorites",ownerToken,null,null).body())
                    .get("items").size()).isZero();

            // Exercise the M2 write boundary M4 calls, without fabricating M4 admin authorization/audit.
            new org.springframework.transaction.support.TransactionTemplate(transactions)
                    .executeWithoutResult(tx -> posts.hide(Long.parseLong(id),owner,"测试处置"));
            assertThat(get(client,path).statusCode()).isEqualTo(404);
            var invalid = json.readTree(write(client,"GET","/me/favorites",readerToken,null,null).body()).get("items").get(0);
            assertThat(invalid.get("available").asBoolean()).isFalse();
            assertThat(invalid.get("post").isNull()).isTrue();
            assertThat(write(client,"DELETE",path + "/favorite",readerToken,null,null).statusCode()).isEqualTo(200);
            assertThat(db.queryForObject("SELECT COUNT(*) FROM favorite WHERE user_id=?",Long.class,reader)).isZero();
            assertThat(db.queryForObject("SELECT COUNT(*) FROM notification WHERE user_id=?",Long.class,owner)).isEqualTo(1);
        } finally {
            for (long actor : actors) {
                db.update("DELETE FROM notification WHERE user_id=?",actor);
                db.update("DELETE FROM favorite WHERE user_id=?",actor);
                db.update("DELETE FROM post_like WHERE user_id=?",actor);
                db.update("DELETE FROM comment WHERE author_id=?",actor);
            }
            for (long actor : actors) db.update("DELETE FROM post WHERE author_id=?",actor);
            for (long actor : actors) db.update("DELETE FROM user_restriction WHERE user_id=? OR created_by=?",actor,actor);
            for (long actor : actors) {
                db.update("DELETE FROM auth_session WHERE user_id=?",actor);
                db.update("DELETE FROM user_account WHERE id=?",actor);
            }
        }
    }

    private long createActor(String token,java.util.List<Long> actors) {
        db.update("""
                INSERT INTO user_account(email,verified_at,rules_confirmed_at,opened_at,password_hash,
                password_created_at,nickname,bio,profile_updated_at)
                VALUES(?,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6),UTC_TIMESTAMP(6),'test-only',
                UTC_TIMESTAMP(6),'契约测试用户','',UTC_TIMESTAMP(6))
                """,token + "@example.invalid");
        long actor = db.queryForObject("SELECT id FROM user_account WHERE email=?",Long.class,token + "@example.invalid");
        actors.add(actor);
        db.update("""
                INSERT INTO auth_session(user_id,token_digest,status,created_at,expires_at)
                VALUES(?,?,'ACTIVE',UTC_TIMESTAMP(6),DATE_ADD(UTC_TIMESTAMP(6),INTERVAL 1 HOUR))
                """,actor,community.common.Digests.sha256(token));
        return actor;
    }

    private HttpResponse<String> write(HttpClient client,String method,String path,String token,String key,String body)
            throws Exception {
        var builder=HttpRequest.newBuilder(url(path))
                .header("Cookie","community_session="+token).header("Origin","http://localhost:5173");
        if(key!=null) builder.header("Idempotency-Key",key);
        if(body!=null) builder.header("Content-Type","application/json");
        return client.send(builder.method(method,body==null?HttpRequest.BodyPublishers.noBody():
                HttpRequest.BodyPublishers.ofString(body)).build(),HttpResponse.BodyHandlers.ofString());
    }

    private URI url(String path) { return URI.create("http://127.0.0.1:" + port + "/api" + path); }
    private HttpResponse<String> get(HttpClient client, String path) throws Exception {
        return client.send(HttpRequest.newBuilder(url(path)).build(), HttpResponse.BodyHandlers.ofString());
    }
}
