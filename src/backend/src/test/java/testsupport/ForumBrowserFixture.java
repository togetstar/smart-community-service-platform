package testsupport;

import community.CommunityApplication;
import community.post.PostService;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import javax.sql.DataSource;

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
            db.execute("ALTER TABLE user_account ADD COLUMN avatar_url VARCHAR(2048)");
            db.execute("ALTER TABLE user_account ADD COLUMN bio VARCHAR(300) DEFAULT ''");
            db.execute("ALTER TABLE user_account ADD COLUMN profile_updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP");
            ForumFixtures.governance(db, false);
            ErrandFixtures.install(dataSource, false);
            PetFixture.install(dataSource);
            for (int i = 1; i <= 20; i++) {
                posts.publish(2, "fixture-" + i, 12, "校园测试帖子 " + i, "测试数据，仅用于浏览器验证", false);
            }
        };
    }
}
