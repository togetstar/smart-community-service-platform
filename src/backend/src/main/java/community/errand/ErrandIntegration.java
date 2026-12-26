package community.errand;

import community.errand.domain.ErrandTask;
import community.errand.domain.DisputeResolution.Plan;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Arrays;

/** M1/M4/M6 的数据库适配层。权限与确认依据由可信端维护，M7 不提供写入入口。 */
@Component
class ErrandIntegration {
    private final JdbcTemplate db;
    ErrandIntegration(JdbcTemplate db) { this.db = db; }

    boolean has(long actor, String permission) {
        return db.queryForObject("SELECT COUNT(*) FROM errand_permission WHERE user_id=? AND permission_code=?",
                Long.class,actor,permission) > 0;
    }

    void require(long actor, String permission) {
        if (!has(actor,permission)) throw new ErrandTask.Rejected(ErrandTask.Error.PERMISSION_DENIED);
    }

    boolean verified(ErrandTask task, long dispute, String ref) {
        if (ref == null || !ref.matches("[!-~]{1,128}")) return false;
        return !db.queryForList("""
                SELECT reference_id FROM errand_confirmation
                WHERE reference_id=? AND dispute_id=? AND publisher_id=? AND task_version=? FOR UPDATE
                """,String.class,ref,dispute,task.publisherId(),task.version()).isEmpty();
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void audit(long actor, long handling, Plan plan, Instant now) {
        db.update("""
                INSERT INTO errand_audit(handling_id,operator_id,action_code,target_type,target_id,reason,
                task_id,before_status,after_status,created_at)
                VALUES(?,?,'ERRAND_DISPUTE_RESOLVED','ERRAND_DISPUTE',?,?,?,?,?,?)
                """,handling,actor,plan.disputeId(),plan.reason(),plan.task().id(),
                plan.before().name(),plan.task().status().name(),Timestamp.from(now));
    }

    enum Event {
        ACCEPTED("你的任务已被接单"), SUBMITTED("接单人已提交完成，请确认"), CONFIRMED("发布者已确认完成"),
        CANCEL_REQUESTED("对方申请取消任务，请及时答复"), CANCEL_WITHDRAWN("对方已撤回取消申请"),
        CANCEL_RESPONDED("对方已答复取消申请"), CANCEL_TIMEOUT("取消申请已超时"),
        DISPUTE_RESOLVED("纠纷已有处理结果");
        final String text;
        Event(String text) { this.text = text; }
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void notify(long taskId, String eventId, Event kind, long... recipients) {
        for (long user : Arrays.stream(recipients).distinct().sorted().toArray()) {
            db.update("""
                    INSERT INTO notification(user_id,type,event_id,title,summary,target_type,target_id,created_at)
                    VALUES(?,'TASK_PROGRESS',?,'跑腿进度更新',?,'ERRAND',?,CURRENT_TIMESTAMP(6))
                    """,user,eventId,kind.text,taskId);
        }
    }
}
