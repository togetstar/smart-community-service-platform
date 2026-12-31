package community.account;

import community.common.ApiException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Locale;
import java.util.stream.Stream;

@Service
class VerificationService {
    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final AccountService accounts;
    private final Clock clock;
    private final ObjectProvider<JavaMailSender> mail;
    private final SecureRandom random = new SecureRandom();
    private final SecretKeySpec key;
    // Single-instance deployment: bounded stripes serialize commits, never SMTP.
    private final Object[] locks = Stream.generate(Object::new).limit(256).toArray();

    @Value("${account.code-ttl:5m}") private Duration ttl;
    @Value("${account.resend-delay:60s}") private Duration delay;
    @Value("${account.hourly-limit:10}") private int hourlyLimit;
    @Value("${account.max-attempts:5}") private int attempts;
    @Value("${account.mail-from:community@example.invalid}") private String from;

    VerificationService(JdbcTemplate db, TransactionTemplate tx, AccountService accounts, Clock clock,
                        ObjectProvider<JavaMailSender> mail, @Value("${account.code-key:}") String configured) {
        this.db = db;
        this.tx = tx;
        this.accounts = accounts;
        this.clock = clock;
        this.mail = mail;
        byte[] bytes = configured.getBytes(StandardCharsets.UTF_8);
        if (bytes.length == 0) {
            bytes = new byte[32];
            random.nextBytes(bytes);
        }
        key = new SecretKeySpec(bytes, "HmacSHA256");
    }

    private String digest(String email, String code) {
        try {
            var mac = Mac.getInstance("HmacSHA256");
            mac.init(key);
            return HexFormat.of().formatHex(mac.doFinal((email + ":" + code).getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private Object lock(String email) { return locks[Math.floorMod(email.hashCode(), locks.length)]; }

    void send(String email) {
        String code = String.format(Locale.ROOT, "%06d", random.nextInt(1_000_000));
        long id;
        synchronized (lock(email)) {
            id = tx.execute(status -> {
                var now = clock.instant();
                var recent = db.queryForList("""
                        SELECT created_at FROM email_verification_challenge
                        WHERE email=? AND created_at>? ORDER BY created_at DESC,id DESC
                        """, Timestamp.class, email, Timestamp.from(now.minus(Duration.ofHours(1))));
                if (recent.size() >= hourlyLimit || (!recent.isEmpty()
                        && recent.getFirst().toInstant().plus(delay).isAfter(now)))
                    throw new ApiException(429, "VERIFICATION_RATE_LIMITED", "发送过于频繁，请稍后再试");
                db.update("""
                        INSERT INTO email_verification_challenge(email,code_digest,status,created_at,expires_at)
                        VALUES(?,?,'PENDING_DELIVERY',?,?)
                        """, email, digest(email, code), Timestamp.from(now), Timestamp.from(now.plus(ttl)));
                return db.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
            });
        }
        try {
            var message = new SimpleMailMessage();
            message.setFrom(from);
            message.setTo(email);
            message.setSubject("校园社区开通验证码");
            message.setText("你的验证码是 " + code + "，有效期 " + ttl.toSeconds() + " 秒。请勿转发。");
            mail.getObject().send(message);
        } catch (RuntimeException failure) {
            revokePending(id);
            throw new ApiException(503, "VERIFICATION_DELIVERY_UNAVAILABLE", "验证码发送失败，请稍后重试");
        }
        synchronized (lock(email)) {
            tx.executeWithoutResult(status -> {
                if (db.queryForList("""
                        SELECT id FROM email_verification_challenge
                        WHERE id=? AND status='PENDING_DELIVERY' AND expires_at>? FOR UPDATE
                        """, id, Timestamp.from(clock.instant())).isEmpty()) {
                    revokePending(id);
                    return;
                }
                // A newer successful delivery has already revoked every older pending row.
                db.update("""
                        UPDATE email_verification_challenge SET status='REVOKED'
                        WHERE email=? AND id<? AND status IN ('ACTIVE','PENDING_DELIVERY')
                        """, email, id);
                db.update("UPDATE email_verification_challenge SET status='ACTIVE' WHERE id=?", id);
            });
        }
    }

    private void revokePending(long id) {
        db.update("UPDATE email_verification_challenge SET status='REVOKED' WHERE id=? AND status='PENDING_DELIVERY'", id);
    }

    private boolean exists(String email) {
        return !db.queryForList("SELECT id FROM user_account WHERE email=?", email).isEmpty();
    }

    private ApiException duplicate() {
        return new ApiException(409, "ACCOUNT_ALREADY_OPEN", "账号已开通，请直接登录");
    }

    AccountService.Opened open(String email, String code) {
        synchronized (lock(email)) {
            try {
                var result = tx.execute(status -> verifyAndInsert(email, digest(email, code)));
                // Wrong attempts must commit before the HTTP error is raised.
                if (result == null)
                    throw new ApiException(400, "VERIFICATION_CODE_INVALID", "验证码错误或已失效");
                return result;
            } catch (DuplicateKeyException conflict) {
                if (exists(email)) throw duplicate();
                throw conflict;
            }
        }
    }

    private record Challenge(long id, String digest, Timestamp expires, int failures) {}

    private AccountService.Opened verifyAndInsert(String email, String submitted) {
        var active = db.query("""
                SELECT id,code_digest,expires_at,failed_attempts FROM email_verification_challenge
                WHERE active_email=? FOR UPDATE
                """, (rs,i) -> new Challenge(rs.getLong(1), rs.getString(2), rs.getTimestamp(3), rs.getInt(4)), email);
        var now = Timestamp.from(clock.instant());
        var consumed = db.queryForList("""
                SELECT code_digest FROM email_verification_challenge
                WHERE email=? AND status='CONSUMED' ORDER BY created_at DESC,id DESC LIMIT 1
                """, String.class, email);
        if (consumed.contains(submitted) && exists(email)) throw duplicate();
        if (active.isEmpty()) return null;
        var row = active.getFirst();
        if (!now.before(row.expires()) || row.failures() >= attempts) {
            db.update("UPDATE email_verification_challenge SET status='REVOKED' WHERE id=?", row.id());
            return null;
        }
        if (!MessageDigest.isEqual(row.digest().getBytes(StandardCharsets.US_ASCII),
                                   submitted.getBytes(StandardCharsets.US_ASCII))) {
            db.update("UPDATE email_verification_challenge SET failed_attempts=?,status=? WHERE id=?",
                    row.failures()+1, row.failures()+1 >= attempts ? "REVOKED" : "ACTIVE", row.id());
            return null;
        }
        if (exists(email)) throw duplicate();
        var opened = accounts.insert(email, now);
        if (db.update("""
                UPDATE email_verification_challenge SET status='CONSUMED',consumed_at=?
                WHERE id=? AND status='ACTIVE'
                """, now, row.id()) != 1) throw new IllegalStateException("Challenge consumption failed");
        return opened;
    }
}
