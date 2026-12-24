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

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class FoundationTest {
    @LocalServerPort int port;
    @Autowired Flyway flyway;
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

    private URI url(String path) { return URI.create("http://127.0.0.1:" + port + "/api" + path); }
    private HttpResponse<String> get(HttpClient client, String path) throws Exception {
        return client.send(HttpRequest.newBuilder(url(path)).build(), HttpResponse.BodyHandlers.ofString());
    }
}
