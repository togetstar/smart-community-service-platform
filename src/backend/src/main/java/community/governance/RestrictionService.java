package community.governance;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;

@Service
public class RestrictionService {
    public record CurrentRestriction(long id, String type, String reason, Instant startAt, Instant endAt) {}

    private static final String POST = "POST";
    private static final String COMMENT = "COMMENT";

    private final JdbcClient jdbc;
    private final Clock clock;

    public RestrictionService(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public Optional<CurrentRestriction> currentRestriction(long userId, String type) {
        validateType(type);
        Instant now = clock.instant();
        expireEnded(userId, type, now);
        return findCurrent(userId, type, now);
    }

    public Optional<CurrentRestriction> activeRestriction(long userId, String type) {
        return findCurrent(userId, type, clock.instant());
    }

    private Optional<CurrentRestriction> findCurrent(long userId, String type, Instant now) {
        validateType(type);
        return jdbc.sql("""
                SELECT id,type,reason,start_at,end_at FROM user_restriction
                WHERE user_id=:user AND type=:type AND status='ACTIVE'
                  AND start_at<=:now AND (end_at IS NULL OR end_at>:now)
                ORDER BY id DESC LIMIT 1
                """).param("user", userId).param("type", type).param("now", Timestamp.from(now))
                .query((rs, row) -> new CurrentRestriction(rs.getLong("id"), rs.getString("type"),
                        rs.getString("reason"), rs.getTimestamp("start_at").toInstant(),
                        rs.getTimestamp("end_at") == null ? null : rs.getTimestamp("end_at").toInstant()))
                .optional();
    }

    private void validateType(String type) {
        if (!POST.equals(type) && !COMMENT.equals(type)) {
            throw new IllegalArgumentException("不支持的账号限制类型");
        }
    }

    private void expireEnded(long userId, String type, Instant now) {
        long ended = jdbc.sql("""
                SELECT COUNT(*) FROM user_restriction
                WHERE user_id=:user AND type=:type AND status='ACTIVE'
                  AND end_at IS NOT NULL AND end_at<=:now
                """).param("user", userId).param("type", type).param("now", Timestamp.from(now))
                .query(Long.class).single();
        if (ended == 0) return;
        // 复用调用方事务连接做条件更新；无外层事务时自动提交，避免嵌套事务再占用连接池中的第二条连接。
        jdbc.sql("""
                UPDATE user_restriction SET status='EXPIRED'
                WHERE user_id=:user AND type=:type AND status='ACTIVE'
                  AND end_at IS NOT NULL AND end_at<=:now
                """).param("user", userId).param("type", type).param("now", Timestamp.from(now)).update();
    }
}
