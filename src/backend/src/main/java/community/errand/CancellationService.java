package community.errand;

import community.errand.domain.Cancellation;
import community.errand.domain.Cancellation.Action;
import community.errand.domain.Cancellation.State;
import community.errand.domain.ErrandTask;
import community.errand.domain.ErrandTask.Error;
import community.errand.domain.ErrandTask.Rejected;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

import static community.errand.ErrandIntegration.Event.*;
import static community.errand.ErrandStore.*;

@Service
public class CancellationService {
    private final ErrandStore store;
    private final JdbcTemplate db;
    private final ErrandIntegration events;
    private final Duration ttl;
    private final TransactionTemplate tx;

    CancellationService(ErrandStore store, JdbcTemplate db, ErrandIntegration events, TransactionTemplate tx,
                        @Value("${community.errand.cancel-ttl:PT24H}") Duration ttl) {
        this.store=store;
        this.db=db;
        this.events=events;
        this.tx=tx;
        if (ttl.isNegative() || ttl.isZero()) throw new IllegalArgumentException("取消申请期限必须为正");
        this.ttl=ttl;
    }

    record View(String requestId, State status, String reason, String viewerRole, Instant expiresAt, Progress task) {}
    private record Row(Cancellation request,String reason) {
        View view(long actor, ErrandTask task, Cancellation current) {
            return new View(Long.toString(current.id()),current.state(),reason,
                    actor==current.requesterId() ? "REQUESTER" : "RESPONDER",current.expiresAt(),new Progress(task));
        }
    }

    private Row row(ResultSet rs,int index) throws SQLException {
        return new Row(new Cancellation(rs.getLong("id"),rs.getLong("task_id"),rs.getLong("requester_id"),
                rs.getTimestamp("expires_at").toInstant(),State.valueOf(rs.getString("status"))),rs.getString("reason"));
    }

    private Row read(long rid,boolean lock) {
        return db.query("SELECT * FROM cancellation_request WHERE id=?"+(lock?" FOR UPDATE":""),this::row,rid)
                .stream().findFirst().orElseThrow(ErrandStore::missing);
    }

    Cancellation pending(long id) {
        return db.query("SELECT * FROM cancellation_request WHERE task_id=? AND status='PENDING' FOR UPDATE",this::row,id)
                .stream().findFirst().map(Row::request).orElse(null);
    }

    private long other(ErrandTask task, long actor) {
        return actor==task.publisherId() ? task.acceptorId() : task.publisherId();
    }

    void close(ErrandTask task,Cancellation c,Instant now,Long operator) {
        boolean timeout=c.state()==State.TIMED_OUT;
        db.update("""
                UPDATE cancellation_request SET status=?,closed_at=?,closed_by=?,close_reason=?
                WHERE id=? AND status='PENDING'
                """,c.state().name(),Timestamp.from(now),timeout ? null : operator,c.state().name(),c.id());
        if (timeout) events.notify(task.id(),"cancel:"+c.id()+":TIMED_OUT",CANCEL_TIMEOUT,task.publisherId(),task.acceptorId());
        if (c.state()==State.WITHDRAWN)
            events.notify(task.id(),"cancel:"+c.id()+":WITHDRAWN",CANCEL_WITHDRAWN,other(task,c.requesterId()));
    }

    private Cancellation expire(ErrandTask task,Cancellation pending,Instant now) {
        if (pending==null) return null;
        var current=pending.expire(now);
        if (current.state()==State.PENDING) return current;
        close(task,current,now,null);
        return null;
    }

    @Transactional
    public Progress complete(long actor,long id,boolean confirm) {
        var task=store.task(id,true);
        task.requireParticipant(actor);
        var previous=pending(id);
        var now=store.now();
        var active=expire(task,previous,now);
        var next=confirm ? task.confirm(actor,active) : task.submit(actor,active);
        store.save(next,now);
        events.notify(id,"task:"+id+":"+next.version(),confirm ? CONFIRMED : SUBMITTED,other(task,actor));
        return new Progress(next);
    }

    @Transactional
    public Result request(long actor,long id,String reason) {
        var task=store.task(id,true);
        task.requireParticipant(actor);
        if (task.status()==ErrandTask.Status.OPEN) {
            var now=store.now();
            var next=task.cancelOpen(actor,now);
            store.save(next,now);
            return Result.ok(new Progress(next));
        }
        if (!task.inProgress()) throw new Rejected(Error.TASK_STATE_CONFLICT);
        var previous=pending(id);
        var now=store.now();
        var active=expire(task,previous,now);
        if (active!=null) {
            if (active.requesterId()!=actor) throw new Rejected(Error.CANCELLATION_PENDING);
            return Result.ok(read(active.id(),true).view(actor,task,active));
        }
        long rid=store.insert("""
                INSERT INTO cancellation_request(task_id,requester_id,reason,status,created_at,expires_at)
                VALUES(?,?,?,'PENDING',?,?)
                """,id,actor,reason,Timestamp.from(now),Timestamp.from(now.plus(ttl)));
        events.notify(id,"cancel:"+rid+":PENDING",CANCEL_REQUESTED,other(task,actor));
        var row=read(rid,true);
        return Result.created(row.view(actor,task,row.request()));
    }

    @Transactional(readOnly=true)
    public View get(long actor,long rid) {
        var row=read(rid,false);
        var task=store.task(row.request().taskId(),false);
        task.requireParticipant(actor);
        return row.view(actor,task,row.request().expire(store.now()));
    }

    public View respond(long actor,long rid,Action action) {
        var result=tx.execute(s -> {
            long id=read(rid,false).request().taskId();
            var task=store.task(id,true);
            var row=read(rid,true);
            var now=store.now();
            var outcome=row.request().respond(task,actor,action,now);
            var c=outcome.request();
            if (outcome.changed()) {
                if (outcome.late() || action==Action.WITHDRAW) {
                    close(task,c,now,actor);
                } else {
                    db.update("UPDATE cancellation_request SET status=?,responded_at=? WHERE id=?",
                            c.state().name(),Timestamp.from(now),rid);
                    if (action==Action.APPROVE) store.save(outcome.task(),now);
                    events.notify(id,"cancel:"+rid+":"+c.state(),CANCEL_RESPONDED,c.requesterId());
                }
            }
            return row.view(actor,outcome.task(),c);
        });
        // 迟到答复第一次发现超时，先提交双方通知，再返回冲突。
        if (Objects.requireNonNull(result).status()==State.TIMED_OUT) throw new Rejected(Error.CANCELLATION_CLOSED);
        return result;
    }

    public void sweep() {
        var ids=db.queryForList("""
                SELECT id FROM errand_task WHERE status='OPEN' AND deadline_at<=CURRENT_TIMESTAMP(6)
                UNION SELECT task_id FROM cancellation_request WHERE status='PENDING' AND expires_at<=CURRENT_TIMESTAMP(6)
                ORDER BY id LIMIT 200
                """,Long.class);
        for (long id : ids) tx.executeWithoutResult(s -> {
            var task=store.task(id,true);
            var previous=pending(id);
            var now=store.now();
            expire(task,previous,now);
            var next=task.expire(now);
            if (next!=task) store.save(next,now);
        });
    }
}
