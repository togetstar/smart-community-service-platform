package testsupport;

import community.CommunityApplication;
import community.common.ApiException;
import community.integration.ForumPorts;
import community.post.PostService;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import javax.sql.DataSource;
import java.util.Map;

/** Local test fixture only. The production JAR never includes test classes or tokens. */
@TestConfiguration
public class ForumBrowserFixture {
    public static void main(String[] args) {
        SpringApplication app = new SpringApplication(CommunityApplication.class, ForumBrowserFixture.class);
        app.run("--server.address=127.0.0.1", "--server.port=8081",
                "--spring.datasource.url=jdbc:h2:mem:forum_browser;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
                "--spring.datasource.username=sa", "--spring.datasource.password=",
                "--spring.flyway.enabled=false", "--community.allowed-origins=http://127.0.0.1:5173");
    }

    @Bean
    ApplicationRunner browserData(JdbcTemplate db, DataSource dataSource, PostService posts) {
        return args -> {
            ForumFixtures.reset(db, dataSource, false);
            ForumFixtures.governance(db, false);
            ErrandFixtures.install(dataSource, false);
            PetFixture.install(dataSource);
            for (int i = 1; i <= 20; i++) {
                posts.publish(2, "fixture-" + i, 12, "校园测试帖子 " + i, "测试数据，仅用于浏览器验证", false);
            }
        };
    }

    // The only extra HTTP route in the test application. The fixture controller
    // itself validates the test session cookie. Never packaged in the production JAR.
    @Bean
    @org.springframework.core.annotation.Order(5)
    org.springframework.security.web.SecurityFilterChain fixtureProfileSecurity(
            org.springframework.security.config.annotation.web.builders.HttpSecurity http) throws Exception {
        return http.securityMatcher("/me/profile")
                .authorizeHttpRequests(r -> r.requestMatchers(org.springframework.http.HttpMethod.GET,"/me/profile").permitAll().anyRequest().denyAll())
                .build();
    }
    @RestController
    static class FixtureProfile {
        private final ForumPorts.Accounts accounts;
        FixtureProfile(ForumPorts.Accounts accounts) { this.accounts = accounts; }

        @GetMapping("/me/profile")
        Map<String,Object> current(@CookieValue(name="community_session",required=false) String token) {
            long id=accounts.currentUser(token).orElseThrow(() -> new ApiException(401,"AUTH_REQUIRED","请登录后重试"));
            return Map.of("userId",Long.toString(id),"nickname",accounts.namedAuthor(id).get("displayName"));
        }
    }
}
