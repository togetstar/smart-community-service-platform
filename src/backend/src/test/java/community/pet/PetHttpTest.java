package community.pet;

import community.common.Digests;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import javax.sql.DataSource;
import java.net.URI;
import java.net.http.*;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "app.allowed-origins=http://localhost:5173")
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PetHttpTest {
    private static final boolean MYSQL = System.getenv("COMMUNITY_TEST_DB_PASSWORD") != null;
    private static final String ORIGIN = "http://localhost:5173";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private final HttpClient client = HttpClient.newHttpClient();
    @Autowired JdbcTemplate db;
    @Autowired DataSource source;
    @Autowired org.springframework.transaction.PlatformTransactionManager transactions;
    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean
    PetRepository repository;
    @LocalServerPort int port;
    private String token;
    private long actor;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        if (!MYSQL) {
            properties.add("spring.datasource.url", () ->
                    "jdbc:h2:mem:forum_pet;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
            properties.add("spring.datasource.username", () -> "sa");
            properties.add("spring.datasource.password", () -> "");
            properties.add("spring.flyway.enabled", () -> "false");
        }
    }

    @BeforeAll
    void prepare() throws Exception {
        if (!MYSQL) {
            testsupport.ForumFixtures.reset(db, source, false);
            testsupport.PetFixture.install(source);
        } else {
            assertThat(db.queryForObject("SELECT DATABASE()", String.class)).isEqualTo("community_test");
        }
    }

    @BeforeEach
    void newAccount() {
        token = UUID.randomUUID().toString();
        if (MYSQL) {
            String email = token + "@example.invalid";
            db.update("""
                    INSERT INTO user_account(email,verified_at,rules_confirmed_at,opened_at,password_hash,
                    password_created_at,nickname,bio,profile_updated_at)
                    VALUES(?,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6),UTC_TIMESTAMP(6),'test-only',
                    UTC_TIMESTAMP(6),'宠物测试','',UTC_TIMESTAMP(6))
                    """, email);
            actor = db.queryForObject("SELECT id FROM user_account WHERE email=?", Long.class, email);
            db.update("""
                    INSERT INTO auth_session(user_id,token_digest,status,created_at,expires_at)
                    VALUES(?,?,'ACTIVE',UTC_TIMESTAMP(6),DATE_ADD(UTC_TIMESTAMP(6),INTERVAL 1 HOUR))
                    """, actor, Digests.sha256(token));
        } else {
            actor = 10;
            db.update("INSERT INTO user_account VALUES(?,?)", actor, "宠物测试");
            db.update("INSERT INTO auth_session VALUES(?,?,'ACTIVE',?)", actor, Digests.sha256(token),
                    Timestamp.from(Instant.now().plusSeconds(3600)));
        }
    }

    @AfterEach
    void clean() {
        db.update("DELETE FROM check_in_record WHERE pet_id IN (SELECT id FROM pet WHERE user_id=?)", actor);
        db.update("DELETE FROM pet WHERE user_id=?", actor);
        db.update("DELETE FROM auth_session WHERE token_digest=?", Digests.sha256(token));
        db.update("DELETE FROM user_account WHERE id=?", actor);
    }

    @AfterAll void close() { client.close(); }

    private record Reply(int status, JsonNode json) {}

    private Reply call(String method, String suffix, String cookie, String origin, String body) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/me/pet" + suffix))
                .timeout(java.time.Duration.ofSeconds(20));
        if (cookie != null) request.header("Cookie", "community_session=" + cookie);
        if (origin != null) request.header("Origin", origin);
        if (body != null) request.header("Content-Type", "application/json");
        var response = client.send(request.method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() < 300)
            assertThat(response.headers().firstValue("Cache-Control").orElse("")).contains("private", "no-store");
        return new Reply(response.statusCode(), JSON.readTree(response.body()));
    }

    private Reply call(String method) throws Exception {
        return call(method, method.equals("POST") ? "/check-ins" : "", token, ORIGIN, null);
    }

    private List<Reply> race(String method) throws Exception {
        var start = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            Callable<Reply> action = () -> {
                start.await(5, TimeUnit.SECONDS);
                return call(method);
            };
            var a = pool.submit(action);
            var b = pool.submit(action);
            return List.of(a.get(25, TimeUnit.SECONDS), b.get(25, TimeUnit.SECONDS));
        }
    }

    @Test void onlySessionOwnerCanOperate() throws Exception {
        for (String method : List.of("GET", "PUT", "POST")) {
            assertThat(call(method, method.equals("POST") ? "/check-ins" : "", null, ORIGIN, null).status).isEqualTo(401);
        }
        assertThat(call("PUT", "", token, null, null).status).isEqualTo(403);
        assertThat(call("GET", "?userId=2", token, ORIGIN, null).status).isEqualTo(400);
        assertThat(call("POST", "/check-ins", token, ORIGIN, "{\"dailyGrowth\":999}").status).isEqualTo(400);
        assertThat(call("GET").json.get("code").asText()).isEqualTo("PET_NOT_FOUND");
        assertThat(call("POST").json.get("code").asText()).isEqualTo("PET_NOT_INITIALIZED");
        assertThat(call("PUT").status).isEqualTo(201);
        if (!MYSQL) assertThat(call("GET", "", "token2", ORIGIN, null).status).isEqualTo(404);
    }

    @Test void parallelInitializationAndCheckInAreIdempotent() throws Exception {
        var init = race("PUT");
        assertThat(init).extracting(Reply::status).containsExactlyInAnyOrder(200, 201);
        assertThat(init.getFirst().json).isEqualTo(init.getLast().json);
        String id = init.getFirst().json.get("id").asText();
        var replies = race("POST");
        assertThat(replies).extracting(Reply::status).containsExactlyInAnyOrder(200, 201);
        for (var result : replies) {
            assertThat(result.json.get("duplicate").asBoolean()).isEqualTo(result.status == 200);
            assertThat(result.json.get("growthDelta").asLong()).isEqualTo(result.status == 201 ? 5L : 0L);
            assertThat(result.json.get("pet").get("checkedInToday").asBoolean()).isTrue();
        }
        assertThat(db.queryForObject("SELECT COUNT(*) FROM check_in_record WHERE pet_id=?", Long.class,
                Long.parseLong(id))).isEqualTo(1);
        var refresh = call("GET");
        assertThat(refresh.json.get("growthValue").asLong()).isEqualTo(5);
        assertThat(refresh.json.get("stage").asText()).isEqualTo("幼年");
        assertThat(call("PUT").json).isEqualTo(refresh.json);
        assertThat(call("POST").json.get("growthDelta").asLong()).isZero();
    }

    @Test void midnightInShanghaiChangesTheDayAndTheStage() {
        var midnight = Instant.parse("2026-12-24T16:00:00Z");
        var before = new PetService(repository, java.time.Clock.fixed(midnight.minusSeconds(1),
                java.time.ZoneOffset.UTC), transactions, "demo-1");
        var after = new PetService(repository, java.time.Clock.fixed(midnight,
                java.time.ZoneOffset.UTC), transactions, "demo-1");
        var original = before.ensure(actor);
        assertThat(original.created()).isTrue();
        assertThat(before.checkIn(actor).businessDate()).isEqualTo(java.time.LocalDate.of(2026, 12, 24));
        assertThat(after.get(actor).checkedInToday()).isFalse();
        var next = after.checkIn(actor);
        assertThat(next.businessDate()).isEqualTo(java.time.LocalDate.of(2026, 12, 25));
        assertThat(next.pet().growthValue()).isEqualTo(10);
        assertThat(next.pet().stage()).isEqualTo("成长");
        assertThat(after.get(actor)).isEqualTo(next.pet());
        assertThat(db.queryForObject("SELECT COUNT(*) FROM check_in_record WHERE pet_id=?", Long.class,
                Long.parseLong(original.pet().id()))).isEqualTo(2L);
    }

    @Test void failedGrowthUpdateRollsBackReward() throws Exception {
        long id = Long.parseLong(call("PUT").json.get("id").asText());
        // 第一次在同一事务中使更新条件不匹配，触发 apply 的行数检查和事务回滚。
        doAnswer(invocation -> {
            db.update("UPDATE pet SET growth_value=1 WHERE id=?", id);
            return invocation.callRealMethod();
        }).doCallRealMethod().when(repository).apply(any(), any(), any());
        assertThat(call("POST").status).isEqualTo(503);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM check_in_record WHERE pet_id=?", Long.class,id)).isZero();
        assertThat(call("GET").json.get("growthValue").asLong()).isZero();
        assertThat(call("POST").status).isEqualTo(201);
    }
}
