package community.errand;

import community.common.ApiException;
import community.common.Digests;
import community.common.Inputs;
import community.common.Inputs.Paging;
import community.errand.domain.ErrandTask;
import community.errand.domain.ErrandTask.Error;
import community.errand.domain.ErrandTask.Rejected;
import community.errand.domain.ErrandTask.Status;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.*;

import static community.errand.ErrandStore.*;
import static community.errand.ErrandIntegration.Event.ACCEPTED;

@Service
class ErrandService {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private final ErrandStore store;
    private final JdbcTemplate db;
    private final ErrandIntegration integration;
    private final TransactionTemplate tx;

    ErrandService(ErrandStore store, JdbcTemplate db, ErrandIntegration integration, TransactionTemplate tx) {
        this.store=store;
        this.db=db;
        this.integration=integration;
        this.tx=tx;
    }

    private static Map<String,Object> summary(ResultSet rs, Instant now) throws SQLException {
        var row = new LinkedHashMap<String,Object>();
        row.put("id",rs.getString("id"));
        row.put("summary",rs.getString("summary"));
        row.put("rewardCents",rs.getInt("reward_cents"));
        var deadline=rs.getTimestamp("deadline_at").toInstant();
        row.put("deadlineAt",deadline);
        var status=Status.valueOf(rs.getString("status"));
        row.put("status",status==Status.OPEN && !deadline.isAfter(now) ? Status.EXPIRED : status);
        row.put("createdAt",rs.getTimestamp("created_at").toInstant());
        return row;
    }

    Inputs.Page<Map<String,Object>> list(long actor, String role, Status status, Integer min, Integer max, Paging page) {
        var now=store.now();
        var args=new ArrayList<Object>();
        String sql="SELECT id,summary,reward_cents,deadline_at,status,created_at FROM errand_task WHERE ";
        if (role!=null) {
            sql+=switch (role) {
                case "publisher" -> "publisher_id=?";
                case "acceptor" -> "acceptor_id=?";
                default -> throw ApiException.invalid();
            };
            args.add(actor);
        } else {
            if (min!=null && min<0 || max!=null && max<0 || min!=null && max!=null && min>max)
                throw ApiException.invalid();
            if (status==Status.OPEN || status==null) {
                sql+="status='OPEN' AND deadline_at>?";
                args.add(Timestamp.from(now));
            } else if (status==Status.EXPIRED) {
                sql+="(status='EXPIRED' OR (status='OPEN' AND deadline_at<=?))";
                args.add(Timestamp.from(now));
            } else {
                sql+="status=?";
                args.add(status.name());
            }
            if (min!=null) { sql+=" AND reward_cents>=?"; args.add(min); }
            if (max!=null) { sql+=" AND reward_cents<=?"; args.add(max); }
        }
        args.add(page.limit());
        args.add(page.offset());
        return page.result(db.query(sql+" ORDER BY created_at DESC,id DESC LIMIT ? OFFSET ?",
                (rs,i)->summary(rs,now),args.toArray()));
    }

    Map<String,Object> detail(long actor, long id) {
        var now=store.now();
        var row=db.query("""
                SELECT id,summary,content,reward_cents,deadline_at,status,created_at,publisher_id,acceptor_id
                FROM errand_task WHERE id=?
                """,(rs,i)->{
            var data=summary(rs,now);
            data.put("content",rs.getString("content"));
            data.put("viewerRole",actor==rs.getLong("publisher_id") ? "PUBLISHER" :
                    actor==rs.getLong("acceptor_id") ? "ACCEPTOR" : "NONE");
            data.put("hasAcceptor",rs.getObject("acceptor_id")!=null);
            return data;
        },id).stream().findFirst().orElseThrow(ErrandStore::missing);
        if (!"NONE".equals(row.get("viewerRole"))) {
            row.put("pendingCancellationId",db.queryForList("""
                    SELECT id FROM cancellation_request WHERE task_id=? AND status='PENDING' AND expires_at>?
                    """,String.class,id,Timestamp.from(now)).stream().findFirst().orElse(null));
            row.put("disputeIds",db.queryForList("SELECT id FROM task_dispute WHERE task_id=? ORDER BY id DESC",
                    String.class,id));
        }
        return row;
    }

    record Handover(String privateHandover) {}
    Handover handover(long actor, long id, boolean admin) {
        if (admin) integration.require(actor,"errand:private:read");
        String sql="SELECT private_handover FROM errand_task WHERE id=?";
        if (!admin) sql+=" AND (publisher_id=? OR acceptor_id=?)";
        return db.query(sql,(rs,i)->new Handover(rs.getString(1)),
                admin ? new Object[]{id} : new Object[]{id,actor,actor})
                .stream().findFirst().orElseThrow(ErrandStore::missing);
    }

    static int positive(Object value) {
        if (!(value instanceof Integer n) || n<1) throw ApiException.invalid();
        return n;
    }

    private record Published(String taskId, Status status, long version, boolean duplicate) {}

    private Optional<Result> replay(long actor,String key,String hash) {
        return db.query("""
                SELECT id,status,version,payload_hash FROM errand_task WHERE publisher_id=? AND request_key=?
                """,(rs,i)->{
            if (!hash.equals(rs.getString("payload_hash")))
                throw new ApiException(409,"IDEMPOTENCY_CONFLICT","发布键已用于其他内容，请核对原任务");
            return Result.ok(new Published(rs.getString("id"),Status.valueOf(rs.getString("status")),
                    rs.getLong("version"),true));
        },actor,key).stream().findFirst();
    }

    private static ApiException uncertain() {
        return new ApiException(503,"SUBMISSION_NOT_CONFIRMED","发布结果未知，请保留原表单重试");
    }

    Result publish(long actor, String key, Map<String,Object> form) {
        if (integration.has(actor,"errand:publish:blocked")) throw new Rejected(Error.PERMISSION_DENIED);
        Inputs.keys(form,Set.of("summary","content","rewardCents","deadlineAt","privateHandover"));
        if (!key.matches("[a-zA-Z0-9_-]{1,128}")) throw ApiException.invalid();
        var summary=Inputs.text(form.get("summary"),120,true);
        var content=Inputs.text(form.get("content"),5000,true);
        var handover=form.get("privateHandover")==null ? null : Inputs.text(form.get("privateHandover"),2000,false);
        int reward=positive(form.get("rewardCents"));
        Instant deadline;
        try {
            deadline=Instant.parse(Inputs.text(form.get("deadlineAt"),40,true));
        } catch (DateTimeParseException ex) { throw ApiException.invalid(); }
        if (deadline.isBefore(Instant.EPOCH) || deadline.isAfter(Instant.parse("9999-12-31T23:59:59Z"))
                || deadline.getNano()%1000!=0) throw ApiException.invalid();
        var hash=Digests.sha256(JSON.writeValueAsString(new Object[]{summary,content,reward,deadline.toString(),handover}));
        try {
            try {
                return tx.execute(s -> replay(actor,key,hash).orElseGet(() -> {
                    var now=store.now();
                    if (!deadline.isAfter(now)) throw ApiException.invalid();
                    long id=store.insert("""
                            INSERT INTO errand_task(publisher_id,summary,content,reward_cents,deadline_at,
                                private_handover,request_key,payload_hash,status,created_at)
                            VALUES(?,?,?,?,?,?,?,?,'OPEN',?)
                            """,actor,summary,content,reward,Timestamp.from(deadline),handover,key,hash,Timestamp.from(now));
                    return Result.created(new Published(Long.toString(id),Status.OPEN,1,false));
                }));
            } catch (DuplicateKeyException collision) {
                // 唯一键竞争失败的事务已经回滚，用新的读视图取胜者。
                return tx.execute(s -> replay(actor,key,hash).orElseThrow(ErrandService::uncertain));
            }
        } catch (DataAccessException | org.springframework.transaction.TransactionException ex) {
            throw uncertain();
        }
    }

    @org.springframework.transaction.annotation.Transactional
    public Progress accept(long actor,long id) {
        var task=store.task(id,true);
        var now=store.now();
        var next=task.accept(actor,now);
        if (next==task) return new Progress(task);
        int rows=db.update("""
                UPDATE errand_task SET acceptor_id=?,accepted_at=?,status='ACCEPTED',version=version+1
                WHERE id=? AND publisher_id<>? AND status='OPEN' AND acceptor_id IS NULL AND deadline_at>?
                """,actor,Timestamp.from(now),id,actor,Timestamp.from(now));
        if (rows!=1) throw new Rejected(Error.TASK_STATE_CONFLICT);
        integration.notify(id,"task:"+id+":"+next.version(),ACCEPTED,task.publisherId());
        return new Progress(next);
    }
}
