package community.account;

import community.common.ApiException;
import community.common.Digests;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;

@Service
class AccountService {
    private final JdbcTemplate db;
    private final Clock clock;
    private final Duration lifetime;
    private final SecureRandom random = new SecureRandom();
    private final Pbkdf2PasswordEncoder passwords = Pbkdf2PasswordEncoder.defaultsForSpringSecurity_v5_8();
    private final String dummyHash = passwords.encode(secret(16));

    AccountService(JdbcTemplate db, Clock clock, @Value("${account.session-ttl:7d}") Duration lifetime) {
        this.db = db;
        this.clock = clock;
        this.lifetime = lifetime;
    }

    private String secret(int bytes) {
        byte[] value = new byte[bytes];
        random.nextBytes(value);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(value);
    }

    record Opened(String userId, String initialPassword) {}
    record Login(String userId, Instant expiresAt) {}
    record Profile(String userId, String nickname, String avatarUrl, String bio, Instant updatedAt) {}

    // Called in the same transaction as challenge consumption.
    Opened insert(String email, Timestamp now) {
        String password = secret(12);
        db.update("""
                INSERT INTO user_account(email, verified_at, rules_confirmed_at, opened_at,
                    password_hash, password_created_at, nickname, bio, profile_updated_at)
                VALUES(?,?,?,?,?,?,?,'',?)
                """, email, now, now, now, passwords.encode(password), now, "同学" + secret(6), now);
        return new Opened(db.queryForObject("SELECT LAST_INSERT_ID()", String.class), password);
    }

    Login login(String email, String password, String token) {
        record Credentials(long id, String hash) {}
        var rows = db.query("SELECT id,password_hash FROM user_account WHERE email=?",
                (rs, i) -> new Credentials(rs.getLong(1), rs.getString(2)), email);
        if (!passwords.matches(password, rows.isEmpty() ? dummyHash : rows.getFirst().hash()) || rows.isEmpty())
            throw new ApiException(401, "INVALID_CREDENTIALS", "邮箱或密码错误");
        long id = rows.getFirst().id();
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        Instant expires = now.plus(lifetime);
        db.update("""
                INSERT INTO auth_session(user_id,token_digest,status,created_at,expires_at)
                VALUES(?,?,'ACTIVE',?,?)
                """, id, Digests.sha256(token), Timestamp.from(now), Timestamp.from(expires));
        return new Login(Long.toString(id), expires);
    }

    String newToken() { return secret(32); }

    void logout(String token) {
        if (token == null || token.isBlank()) return;
        var now = Timestamp.from(clock.instant());
        db.update("""
                UPDATE auth_session SET status='LOGGED_OUT',invalidated_at=?
                WHERE token_digest=? AND status='ACTIVE' AND expires_at>?
                """, now, Digests.sha256(token), now);
    }

    Profile profile(long id) {
        return db.queryForObject("SELECT nickname,avatar_url,bio,profile_updated_at FROM user_account WHERE id=?",
                (rs,i) -> new Profile(Long.toString(id), rs.getString(1), rs.getString(2),
                        rs.getString(3), rs.getTimestamp(4).toInstant()), id);
    }
}
