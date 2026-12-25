package community.errand;

import community.common.ApiException;
import community.common.Inputs.Page;
import community.common.Inputs.Paging;
import community.errand.domain.DisputeResolution;
import community.errand.domain.ErrandTask;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

import static community.errand.ErrandStore.*;
import static community.errand.domain.DisputeResolution.*;
import static community.errand.domain.ErrandTask.Error.DISPUTE_CONFLICT;

@Service
@Transactional(isolation=Isolation.READ_COMMITTED)
class DisputeService {
    private static final String HANDLE="errand:dispute:handle";
    private final ErrandStore store;
    private final JdbcTemplate db;
    private final CancellationService cancellations;
    private final ErrandIntegration integration;

    DisputeService(ErrandStore store,JdbcTemplate db,CancellationService cancellations,ErrandIntegration integration) {
        this.store=store;
        this.db=db;
        this.cancellations=cancellations;
        this.integration=integration;
    }

    record Resolution(String opinion,String reason,String beforeStatus,String afterStatus,Instant handledAt) {}
    record Dispute(String id,String taskId,String status,String description,Instant createdAt,Resolution resolution) {}
    record CaseView(Dispute dispute,Progress task) {}
    record Message(String id,String disputeId,String senderId,String senderRole,String content,Instant createdAt) {}

    private static final String SELECT="""
            SELECT d.id,d.task_id,d.status,d.created_at,r.opinion,r.reason,r.before_status,r.after_status,r.handled_at,
              (SELECT content FROM dispute_message WHERE dispute_id=d.id ORDER BY created_at,id LIMIT 1) AS description
            FROM task_dispute d LEFT JOIN dispute_handling_record r ON r.dispute_id=d.id
            """;

    private Dispute row(ResultSet rs,int index) throws SQLException {
        var handled=rs.getTimestamp("handled_at");
        var resolution=handled==null ? null : new Resolution(rs.getString("opinion"),rs.getString("reason"),
                rs.getString("before_status"),rs.getString("after_status"),handled.toInstant());
        return new Dispute(rs.getString("id"),rs.getString("task_id"),rs.getString("status"),
                rs.getString("description"),rs.getTimestamp("created_at").toInstant(),resolution);
    }

    private Dispute read(long did) {
        return db.query(SELECT+" WHERE d.id=?",this::row,did).stream().findFirst().orElseThrow(ErrandStore::missing);
    }

    private ErrandTask parent(long actor,long did,boolean admin,boolean lock) {
        if (admin) integration.require(actor,HANDLE);
        long id=db.queryForList("SELECT task_id FROM task_dispute WHERE id=?",Long.class,did)
                .stream().findFirst().orElseThrow(ErrandStore::missing);
        var task=store.task(id,lock);
        if (!admin) task.requireParticipant(actor);
        return task;
    }

    private boolean lockPending(long did,long id) {
        return db.queryForList("SELECT status FROM task_dispute WHERE id=? AND task_id=? FOR UPDATE",
                String.class,did,id).stream().findFirst().orElseThrow(ErrandStore::missing).equals("PENDING");
    }

    public Page<Dispute> list(long actor,String status,Paging page) {
        integration.require(actor,HANDLE);
        if (status!=null && !List.of("PENDING","RESOLVED").contains(status)) throw ApiException.invalid();
        return page.result(db.query(SELECT+"""
                WHERE (? IS NULL OR d.status=?) ORDER BY d.created_at DESC,d.id DESC LIMIT ? OFFSET ?
                """,this::row,status,status,page.limit(),page.offset()));
    }

    public Object get(long actor,long did,boolean admin) {
        var task=parent(actor,did,admin,false);
        var dispute=read(did);
        return admin ? new CaseView(dispute,new Progress(task)) : dispute;
    }

    public Result open(long actor,long id,String description) {
        var task=store.task(id,true);
        task.requireParticipant(actor);
        if (task.acceptorId()==null) throw ApiException.invalid();
        var current=db.queryForList("SELECT id FROM task_dispute WHERE task_id=? AND status='PENDING' FOR UPDATE",
                Long.class,id);
        if (!current.isEmpty()) return Result.ok(read(current.getFirst()));
        long did=store.insert("""
                INSERT INTO task_dispute(task_id,submitter_id,status,created_at) VALUES(?,?,'PENDING',CURRENT_TIMESTAMP(6))
                """,id,actor);
        append(task,did,actor,description);
        return Result.created(read(did));
    }

    private Message message(ErrandTask task,ResultSet rs) throws SQLException {
        return new Message(rs.getString("id"),rs.getString("dispute_id"),rs.getString("sender_id"),
                task.publisherId()==rs.getLong("sender_id") ? "PUBLISHER" : "ACCEPTOR",
                rs.getString("content"),rs.getTimestamp("created_at").toInstant());
    }

    private Message append(ErrandTask task,long did,long actor,String content) {
        long mid=store.insert("""
                INSERT INTO dispute_message(dispute_id,sender_id,content,created_at) VALUES(?,?,?,CURRENT_TIMESTAMP(6))
                """,did,actor,content);
        return db.queryForObject("SELECT * FROM dispute_message WHERE id=?",(rs,i)->message(task,rs),mid);
    }

    public Message send(long actor,long did,String content) {
        var task=parent(actor,did,false,true);
        if (!lockPending(did,task.id())) throw new ErrandTask.Rejected(DISPUTE_CONFLICT);
        return append(task,did,actor,content);
    }

    public Page<Message> messages(long actor,long did,boolean admin,Paging page) {
        var task=parent(actor,did,admin,false);
        return page.result(db.query("""
                SELECT * FROM dispute_message WHERE dispute_id=? ORDER BY created_at,id LIMIT ? OFFSET ?
                """,(rs,i)->message(task,rs),did,page.limit(),page.offset()));
    }

    public CaseView resolve(long actor,long did,Command command) {
        var task=parent(actor,did,true,true);
        var cancellation=cancellations.pending(task.id());
        boolean pending=lockPending(did,task.id());
        int count=db.queryForList("SELECT id FROM dispute_message WHERE dispute_id=? FOR UPDATE",Long.class,did).size();
        integration.require(actor,HANDLE);
        boolean adjust=command.action()==Action.COMPLETE && integration.has(actor,"errand:state:adjust");
        var authority=new Authority(true,adjust,adjust && integration.verified(task,did,command.confirmationRef()));
        var now=store.now();
        var plan=DisputeResolution.decide(task,new Snapshot(did,task.id(),pending,count),cancellation,command,authority,now);
        if (plan.cancellation()!=null) cancellations.close(task,plan.cancellation(),now,actor);
        if (plan.task()!=task) store.save(plan.task(),now);
        long handling=store.insert("""
                INSERT INTO dispute_handling_record(dispute_id,operator_id,opinion,reason,confirmation_ref,
                    before_status,after_status,handled_at) VALUES(?,?,?,?,?,?,?,?)
                """,did,actor,plan.opinion(),plan.reason(),plan.confirmationRef(),
                task.status().name(),plan.task().status().name(),Timestamp.from(now));
        db.update("UPDATE task_dispute SET status='RESOLVED' WHERE id=?",did);
        integration.audit(actor,handling,plan,now);
        integration.notify(task.id(),plan.eventId(),ErrandIntegration.Event.DISPUTE_RESOLVED,
                task.publisherId(),task.acceptorId());
        return new CaseView(read(did),new Progress(plan.task()));
    }
}
