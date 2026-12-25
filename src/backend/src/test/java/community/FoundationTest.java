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
    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void migrationCanRunAgainAndOnlyActiveBoardsArePublic() throws Exception {
        assertThat(flyway.migrate().migrationsExecuted).isZero();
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
