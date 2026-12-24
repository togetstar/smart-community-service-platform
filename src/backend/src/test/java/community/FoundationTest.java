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

    @Test
    void migrationCanRunAgainAndOnlyActiveBoardsArePublic() throws Exception {
        assertThat(flyway.migrate().migrationsExecuted).isZero();
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/boards")).build();
        try (var client = HttpClient.newHttpClient()) {
            var response = client.send(request, HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).isEqualTo(200);
            var items = JsonMapper.builder().build().readTree(response.body()).get("items");
            assertThat(items.size()).isEqualTo(2);
            assertThat(items.get(0).get("id").asText()).isEqualTo("12");
            assertThat(items.get(1).get("id").asText()).isEqualTo("13");
        }
    }
}
