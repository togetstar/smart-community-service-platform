package community;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;

@ActiveProfiles("test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties={"app.allowed-origins=http://localhost:5173","account.max-attempts=2"})
class AccountHttpTest {
    @LocalServerPort int port;
    @Autowired JdbcTemplate db;
    @MockitoBean JavaMailSender sender;
    private final HttpClient client = HttpClient.newHttpClient();
    private final JsonMapper json = JsonMapper.builder().build();
    private final String email = UUID.randomUUID() + "@qq.com";
    private volatile String code;

    @AfterEach void cleanup() {
        client.close();
        db.update("DELETE FROM post WHERE author_id IN (SELECT id FROM user_account WHERE email=?)", email);
        db.update("DELETE FROM auth_session WHERE user_id IN (SELECT id FROM user_account WHERE email=?)", email);
        db.update("DELETE FROM user_account WHERE email=?", email);
        db.update("DELETE FROM email_verification_challenge WHERE email=?", email);
    }

    private HttpResponse<String> call(String path, Object body, String cookie) {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/" + path));
        if (body != null) request.header("Content-Type","application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
        if (cookie != null) request.header("Origin","http://localhost:5173");
        if (cookie != null && !cookie.isEmpty()) request.header("Cookie",cookie);
        if (path.equals("posts")) request.header("Idempotency-Key", UUID.randomUUID().toString());
        return client.sendAsync(request.build(), HttpResponse.BodyHandlers.ofString()).join();
    }

    private void sendCode() {
        doAnswer(invocation -> {
            SimpleMailMessage mail = invocation.getArgument(0);
            var match = Pattern.compile("[0-9]{6}").matcher(mail.getText());
            if (!match.find()) throw new AssertionError("missing code");
            code = match.group();
            return null;
        }).when(sender).send(any(SimpleMailMessage.class));
        assertThat(call("account-verification-codes", Map.of("email", email), "").statusCode()).isEqualTo(202);
    }

    private Map<String,Object> opening(String digits, boolean confirm) {
        return Map.of("email", email.toUpperCase(java.util.Locale.ROOT), "verificationCode",digits, "rulesConfirmed",confirm);
    }

    private String login(String password) {
        var result = call("auth/login", Map.of("email",email,"password",password),"");
        assertThat(result.statusCode()).isEqualTo(200);
        String cookie = result.headers().firstValue("Set-Cookie").orElseThrow();
        assertThat(cookie.contains("HttpOnly") && cookie.contains("SameSite=Lax") && cookie.contains("Secure")).isTrue();
        return cookie.split(";")[0];
    }

    @Test void concurrentOpeningAndIndependentSessions() {
        sendCode();
        var first = CompletableFuture.supplyAsync(() -> call("accounts",opening(code,true),""));
        var responses = List.of(call("accounts",opening(code,true),""), first.join());
        assertThat(responses.stream().map(HttpResponse::statusCode)).containsExactlyInAnyOrder(201,409);
        var created = responses.stream().filter(r -> r.statusCode()==201).findFirst().orElseThrow();
        var replay = call("accounts",opening(code,true),"");
        assertThat(replay.statusCode()).isEqualTo(409);
        assertThat(replay.body()).contains("ACCOUNT_ALREADY_OPEN").doesNotContain("initialPassword");
        assertThat(db.queryForObject("""
                SELECT COUNT(*) FROM email_verification_challenge
                WHERE email=? AND status='CONSUMED' AND consumed_at IS NOT NULL
                """, Integer.class, email)).isEqualTo(1);
        String password = json.readTree(created.body()).get("initialPassword").asString();
        assertThat(call("auth/login",Map.of("email",email,"password","wrong"),"").statusCode()).isEqualTo(401);
        String a = login(password), b = login(password);
        var profile = call("me/profile",null,a);
        assertThat(profile.statusCode()).isEqualTo(200);
        assertThat(json.readTree(profile.body()).propertyNames()).containsExactlyInAnyOrder("userId","nickname","avatarUrl","bio","updatedAt");
        var post = Map.of("boardId","12","title","账号联调","body","访客可见","isAnonymous",false);
        var published = call("posts",post,a);
        assertThat(published.statusCode()).isEqualTo(201);
        String path = "posts/" + json.readTree(published.body()).get("postId").asString();
        var guest = call(path,null,null);
        assertThat(guest.statusCode()).isEqualTo(200);
        assertThat(guest.body()).contains("访客可见").doesNotContain(email);
        assertThat(call("auth/logout", Map.of(), a).statusCode()).isEqualTo(204);
        assertThat(call("posts",post,a).statusCode()).isEqualTo(401);
        assertThat(call("auth/logout", Map.of(), a).statusCode()).isEqualTo(204);
        assertThat(call("me/profile",null,a).statusCode()).isEqualTo(401);
        assertThat(call("me/profile",null,b).statusCode()).isEqualTo(200);
        db.update("UPDATE auth_session SET expires_at=UTC_TIMESTAMP(6) WHERE token_digest=?", community.common.Digests.sha256(b.split("=")[1]));
        assertThat(call("me/profile",null,b).statusCode()).isEqualTo(401);
    }

    @Test void invalidInputAndAttemptLimit() {
        assertThat(call("community-policy",null,null).statusCode()).isEqualTo(200);
        assertThat(call("account-verification-codes",Map.of("email",email),null).statusCode()).isEqualTo(403);
        assertThat(call("auth/logout",Map.of(),"").statusCode()).isEqualTo(204);
        assertThat(call("accounts",Map.of("email",email,"verificationCode",123456,"rulesConfirmed",true),"").statusCode()).isEqualTo(400);
        sendCode();
        assertThat(call("account-verification-codes",Map.of("email",email),"").statusCode()).isEqualTo(429);
        assertThat(call("accounts",opening(code,false),"").body()).contains("RULES_CONFIRMATION_REQUIRED");
        String wrong = code.equals("000000") ? "000001" : "000000";
        for (int i=0;i<2;i++) assertThat(call("accounts",opening(wrong,true),"").statusCode()).isEqualTo(400);
        assertThat(call("accounts",opening(code,true),"").statusCode()).isEqualTo(400);
        assertThat(db.queryForObject("SELECT failed_attempts FROM email_verification_challenge WHERE email=? AND status='REVOKED'",Integer.class,email)).isEqualTo(2);
    }

    @Test void expiredCodeIsRevokedWithoutOpeningAccount() {
        sendCode();
        assertThat(db.update("""
                UPDATE email_verification_challenge SET expires_at=UTC_TIMESTAMP(6)
                WHERE email=? AND status='ACTIVE'
                """, email)).isEqualTo(1);

        var result = call("accounts", opening(code, true), "");
        assertThat(result.statusCode()).isEqualTo(400);
        assertThat(json.readTree(result.body()).get("code").asString()).isEqualTo("VERIFICATION_CODE_INVALID");
        assertThat(db.queryForObject("SELECT status FROM email_verification_challenge WHERE email=?",
                String.class, email)).isEqualTo("REVOKED");
        assertThat(db.queryForList("SELECT id FROM user_account WHERE email=?", email)).isEmpty();
    }

    @Test void failedResendPreservesOriginal() {
        sendCode();
        db.update("UPDATE email_verification_challenge SET created_at=created_at-INTERVAL 2 MINUTE WHERE email=?",email);
        doThrow(new MailSendException("unavailable")).when(sender).send(any(SimpleMailMessage.class));
        var failed = call("account-verification-codes", Map.of("email",email),"");
        assertThat(failed.statusCode()).isEqualTo(503);
        assertThat(json.readTree(failed.body()).get("code").asString()).isEqualTo("VERIFICATION_DELIVERY_UNAVAILABLE");
        assertThat(call("accounts",opening(code,true),"").statusCode()).isEqualTo(201);
    }

    @Test void lateReceiptCannotDisplaceNewerDelivery() throws Exception {
        var pending = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        doAnswer(invocation -> {
            if (pending.getCount() > 0) {
                pending.countDown();
                if (!release.await(10, TimeUnit.SECONDS)) throw new AssertionError("delivery timed out");
            }
            return null;
        }).when(sender).send(any(SimpleMailMessage.class));
        var first = CompletableFuture.supplyAsync(() -> call("account-verification-codes",Map.of("email",email),""));
        try {
            assertThat(pending.await(5, TimeUnit.SECONDS)).isTrue();
            db.update("UPDATE email_verification_challenge SET created_at=created_at-INTERVAL 2 MINUTE WHERE email=?",email);
            assertThat(call("account-verification-codes",Map.of("email",email),"").statusCode()).isEqualTo(202);
        } finally {
            release.countDown();
        }
        assertThat(first.join().statusCode()).isEqualTo(202);
        assertThat(db.queryForList("SELECT status FROM email_verification_challenge WHERE email=? ORDER BY id",
                String.class,email)).containsExactly("REVOKED","ACTIVE");
    }

    @Test void failedConsumptionRollsBackAccount() {
        sendCode();
        db.execute("ALTER TABLE email_verification_challenge ADD CONSTRAINT m1_fault CHECK (email <> '" + email + "' OR status <> 'CONSUMED')");
        try {
            var result = call("accounts",opening(code,true),"");
            assertThat(result.statusCode()).isEqualTo(500);
            assertThat(result.body()).contains("INTERNAL_ERROR").doesNotContain("initialPassword");
            assertThat(db.queryForList("SELECT id FROM user_account WHERE email=?",email)).isEmpty();
        } finally {
            db.execute("ALTER TABLE email_verification_challenge DROP CHECK m1_fault");
        }
        assertThat(call("accounts",opening(code,true),"").statusCode()).isEqualTo(201);
    }
}
