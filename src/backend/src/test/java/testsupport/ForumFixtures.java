package testsupport;

import community.common.Digests;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;

public final class ForumFixtures {
    private ForumFixtures() {}

    public static void governance(JdbcTemplate db, boolean mysql) throws Exception {
        String sql=new org.springframework.core.io.ClassPathResource("db/migration/V20261230000001__m4.sql")
                .getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        if (!mysql) sql=sql.replace(" STORED","");
        for (String statement:sql.split(";")) if (!statement.isBlank()) db.execute(statement);
        db.execute(new org.springframework.core.io.ClassPathResource("db/migration/V20270102000237__m4_anonymous_trace.sql")
                .getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
        db.update("INSERT INTO `role`(id,code) VALUES(1,'test')");
        db.update("INSERT INTO user_role VALUES(3,1)");
        db.update("INSERT INTO role_permission SELECT 1,id FROM permission");
    }

    public static void reset(JdbcTemplate db, DataSource dataSource, boolean mysql) throws Exception {
        if (mysql) {
            if (!"community_m2m3_test".equals(db.queryForObject("SELECT DATABASE()", String.class))) throw new IllegalStateException("Refusing to reset a non-test database");
            for (String table : java.util.List.of("errand_audit","errand_confirmation","errand_permission",
                    "dispute_handling_record","dispute_message","task_dispute","cancellation_request","errand_task",
                    "notification","favorite","post_like","comment","post","board",
                    "admin_audit_log","report","role_permission","user_role","permission","`role`",
                    "user_restriction","auth_session","user_account")) db.execute("DROP TABLE IF EXISTS "+table);
        } else {
            try (var connection = dataSource.getConnection()) {
                if (!connection.getMetaData().getURL().startsWith("jdbc:h2:mem:forum")) throw new IllegalStateException("Refusing to reset a non-test database");
            }
            db.execute("DROP ALL OBJECTS");
        }
        db.execute("CREATE TABLE user_account(id BIGINT PRIMARY KEY,nickname VARCHAR(120) NOT NULL)");
        db.execute("""
                CREATE TABLE auth_session(user_id BIGINT NOT NULL, token_digest VARCHAR(64) PRIMARY KEY,
                  status VARCHAR(16) NOT NULL, expires_at TIMESTAMP NOT NULL)
                """);
        String restrictionTable="""
                CREATE TABLE user_restriction(id BIGINT AUTO_INCREMENT PRIMARY KEY,user_id BIGINT NOT NULL,
                  type VARCHAR(16) NOT NULL,reason VARCHAR(500) NOT NULL,start_at DATETIME(6) NOT NULL,
                  end_at DATETIME(6),status VARCHAR(16) NOT NULL,created_by BIGINT NOT NULL,
                  revoked_at TIMESTAMP,revoked_by BIGINT,
                  active_type VARCHAR(16) GENERATED ALWAYS AS (CASE WHEN status='ACTIVE' THEN type ELSE NULL END) STORED,
                  UNIQUE(user_id,active_type))
                """;
        if (!mysql) restrictionTable=restrictionTable.replace(" STORED","");
        db.execute(restrictionTable);
        db.execute("""
                CREATE TABLE notification(id BIGINT AUTO_INCREMENT PRIMARY KEY,user_id BIGINT,type VARCHAR(32),
                  event_id VARCHAR(64),title VARCHAR(120),summary VARCHAR(120),target_type VARCHAR(32),
                  target_id BIGINT,created_at TIMESTAMP, read_at TIMESTAMP NULL, UNIQUE(user_id,type,event_id))
                """);
        String migration=new ClassPathResource("db/migration/V20261218000001__create_board.sql").getContentAsString(StandardCharsets.UTF_8) + "\n" + new ClassPathResource("db/migration/V20261218000002__m2_m3.sql")
                .getContentAsString(StandardCharsets.UTF_8);
        if (!mysql) migration=migration.replace(" CHARACTER SET ascii COLLATE ascii_bin","")
                .replace(" ENGINE=InnoDB DEFAULT CHARSET=utf8mb4","");
        new ResourceDatabasePopulator(new ByteArrayResource(migration.getBytes(StandardCharsets.UTF_8)))
                .execute(dataSource);
        db.update("INSERT INTO user_account(id,nickname) VALUES(1,'小甲'),(2,'小乙'),(3,'小丙')");
        for(int i=1;i<=3;i++) {
            db.update("INSERT INTO auth_session VALUES(?,?,'ACTIVE',?)",i,Digests.sha256("token"+i),
                    Timestamp.from(Instant.now().plusSeconds(3600)));
        }
        db.update("INSERT INTO board(id,name,status,sort_order) VALUES(12,'问答','ACTIVE',1),(13,'闲聊','ACTIVE',2),(14,'历史','DISABLED',3)");
    }
}
