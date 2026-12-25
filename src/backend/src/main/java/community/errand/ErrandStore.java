package community.errand;

import community.errand.domain.ErrandTask;
import community.errand.domain.ErrandTask.Status;
import community.errand.domain.ErrandTask.Rejected;
import community.errand.domain.ErrandTask.Error;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;

@Repository
class ErrandStore {
    final JdbcTemplate db;
    ErrandStore(JdbcTemplate db) { this.db = db; }

    Instant now() {
        return db.queryForObject("SELECT CURRENT_TIMESTAMP(6)", Timestamp.class).toInstant();
    }

    long insert(String sql, Object... args) {
        var keys = new GeneratedKeyHolder();
        db.update(connection -> {
            var statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            for (int i = 0; i < args.length; i++) statement.setObject(i + 1, args[i]);
            return statement;
        }, keys);
        return keys.getKey().longValue();
    }

    static ErrandTask snapshot(ResultSet rs) throws SQLException {
        return new ErrandTask(rs.getLong("id"), rs.getLong("publisher_id"), rs.getObject("acceptor_id",Long.class),
                rs.getTimestamp("deadline_at").toInstant(), Status.valueOf(rs.getString("status")), rs.getLong("version"));
    }

    ErrandTask task(long id, boolean lock) {
        return db.query("""
                SELECT id,publisher_id,acceptor_id,deadline_at,status,version FROM errand_task WHERE id=?
                """ + (lock ? " FOR UPDATE" : ""), (rs,i) -> snapshot(rs),id)
                .stream().findFirst().orElseThrow(ErrandStore::missing);
    }

    static Rejected missing() { return new Rejected(Error.RESOURCE_UNAVAILABLE); }

    void save(ErrandTask task, Instant now) {
        var timeColumn = switch (task.status()) {
            case AWAITING_CONFIRMATION -> "submitted_at";
            case COMPLETED -> "completed_at";
            case CANCELLED -> "cancelled_at";
            case EXPIRED -> "expired_at";
            default -> throw new IllegalArgumentException();
        };
        if (db.update("UPDATE errand_task SET status=?,version=?, " + timeColumn + "=? WHERE id=? AND version=?",
                task.status().name(),task.version(),Timestamp.from(now),task.id(),task.version()-1) != 1)
            throw new Rejected(Error.TASK_STATE_CONFLICT);
    }

    record Progress(String taskId, Status status, long version) {
        Progress(ErrandTask task) { this(Long.toString(task.id()),task.status(),task.version()); }
    }

    record Result(int status, Object value) {
        static Result created(Object value) { return new Result(201,value); }
        static Result ok(Object value) { return new Result(200,value); }
    }
}
