package community.governance;

import community.common.*;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import java.util.*;
import static community.governance.GovernanceSupport.choice;

import community.post.BoardAdminService;
import java.time.Instant;
import java.sql.Timestamp;

@RestController
@Transactional
public class ManagementController {
    private final GovernanceSupport support;
    private final ConflictTransactions transactions;
    private final JdbcTemplate db;
    private final BoardAdminService boards;
    private final RestrictionService restrictions;

    ManagementController(ConflictTransactions transactions,GovernanceSupport support,BoardAdminService boards,RestrictionService restrictions) {
        this.transactions=transactions;
        this.support=support;
        this.db=support.db();
        this.boards=boards;
        this.restrictions=restrictions;
    }

    @GetMapping("/me/permissions")
    public Object permissions() { return Map.of("permissions",support.permissions()); }

    @GetMapping("/admin/boards")
    public Object boards(@RequestParam(required=false) String status,@RequestParam(defaultValue="1") int page,
                         @RequestParam(defaultValue="20") int pageSize) {
        support.require("board:manage");
        return boards.listAdminBoards(status,new Inputs.Paging(page,pageSize));
    }

    record BoardInput(String name,Integer sortOrder,String reason) {}
    record Reason(String reason) {}

    @PostMapping("/admin/boards")
    public ResponseEntity<?> create(@RequestBody BoardInput input) {
        support.require("board:manage");
        String reason=Inputs.text(input.reason,500,true);
        if (input.sortOrder==null) throw ApiException.invalid();
        var row=boards.create(input.name,input.sortOrder);
        support.audit("BOARD_CREATE","BOARD",Inputs.id(row.id()),reason,null);
        return ResponseEntity.status(201).body(Map.of("boardId",row.id()));
    }

    @PatchMapping("/admin/boards/{id}")
    public Object update(@PathVariable String id,@RequestBody BoardInput input) {
        support.require("board:manage");
        if (input.name==null && input.sortOrder==null) throw ApiException.invalid();
        String reason=Inputs.text(input.reason,500,true);
        var row=boards.update(Inputs.id(id),input.name,input.sortOrder);
        support.audit("BOARD_UPDATE","BOARD",Inputs.id(id),reason,null);
        return row;
    }

    @PostMapping("/admin/boards/{id}/disable")
    public Object disable(@PathVariable String id,@RequestBody Reason input) {
        support.require("board:manage");
        String reason=Inputs.text(input.reason,500,true);
        var row=boards.disable(Inputs.id(id));
        support.audit("BOARD_DISABLE","BOARD",Inputs.id(id),reason,null);
        return row;
    }

    @GetMapping("/admin/users")
    public Object users(@RequestParam(required=false) String userId,@RequestParam(required=false) String q,
                        @RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int pageSize) {
        support.require("account:limit");
        var paging=new Inputs.Paging(page,pageSize);
        Long id=userId==null?null:Inputs.id(userId);
        String name=q==null?"":Inputs.text(q,40,true);
        return paging.result(db.query("""
                SELECT id,nickname FROM user_account WHERE (? IS NULL OR id=?) AND LOCATE(?,nickname)>0
                ORDER BY id DESC LIMIT ? OFFSET ?
                """,(r,n)->Map.of("userId",r.getString(1),"nickname",r.getString(2)),
                id,id,name,paging.limit(),paging.offset()));
    }

    private void prepare(long user) {
        if (db.queryForList("SELECT id FROM user_account WHERE id=? FOR UPDATE",Long.class,user).isEmpty())
            throw new ApiException(404,"USER_UNAVAILABLE","账号不存在");
        db.update("UPDATE user_restriction SET status='EXPIRED' WHERE user_id=? AND status='ACTIVE' AND end_at<=?",
                user,support.now());
    }

    @GetMapping("/me/restrictions/current")
    public Object current() {
        long user=support.access().required();
        return Map.of("items",java.util.stream.Stream.of("POST","COMMENT")
                .flatMap(type->restrictions.currentRestriction(user,type).stream())
                .map(r->new Current(Long.toString(r.id()),r.type(),r.reason(),r.startAt(),r.endAt())).toList());
    }

    record Current(String id,String type,String reason,Instant startAt,Instant endAt) {}
    record History(String restrictionId,String type,String status,String reason,Instant startAt,Instant endAt,
                   Instant createdAt,Instant revokedAt) {}
    private static Instant instant(Timestamp value) { return value==null?null:value.toInstant(); }

    @GetMapping("/admin/users/{id}/restrictions")
    public Object history(@PathVariable String id,@RequestParam(required=false) String type,
                          @RequestParam(required=false) String status,@RequestParam(defaultValue="1") int page,
                          @RequestParam(defaultValue="20") int pageSize) {
        support.require("account:limit");
        var paging=new Inputs.Paging(page,pageSize);
        if (type!=null) choice(type,"POST","COMMENT");
        if (status!=null) choice(status,"ACTIVE","REVOKED","EXPIRED");
        prepare(Inputs.id(id));
        return paging.result(db.query("""
                SELECT * FROM user_restriction WHERE user_id=? AND (? IS NULL OR type=?) AND (? IS NULL OR status=?)
                ORDER BY created_at DESC,id DESC LIMIT ? OFFSET ?
                """,(r,n)->new History(r.getString("id"),r.getString("type"),r.getString("status"),
                r.getString("reason"),instant(r.getTimestamp("start_at")),instant(r.getTimestamp("end_at")),
                instant(r.getTimestamp("created_at")),instant(r.getTimestamp("revoked_at"))),
                Inputs.id(id),type,type,status,status,paging.limit(),paging.offset()));
    }

    record Limit(String type,String reason,Instant startAt,Instant endAt) {}
    record Created(String restrictionId,String type,String status,Instant startAt,Instant endAt) {}

    private void recordChange(long user,long id,String type,String reason,boolean revoke) {
        String event=support.audit(revoke?"ACCOUNT_UNLIMIT":"ACCOUNT_LIMIT","USER",user,reason,
                "{\"restrictionId\":\""+id+"\",\"type\":\""+type+"\"}");
        support.send(event,revoke?"ACCOUNT_RESTORED":"ACCOUNT_RESTRICTED",user,"RESTRICTION",id,
                Map.of("restrictionId",Long.toString(id),"restrictionType",type));
    }

    @PostMapping("/admin/users/{id}/restrictions")
    @Transactional(propagation=Propagation.NOT_SUPPORTED)
    public ResponseEntity<?> limit(@PathVariable String id,@RequestBody Limit input) {
        return transactions.execute(() -> {
            long actor=support.require("account:limit");
            long user=Inputs.id(id);
            String type=choice(input.type,"POST","COMMENT");
            String reason=Inputs.text(input.reason,500,true);
            prepare(user);
            var now=support.now();
            Instant start=input.startAt==null?now.toInstant():input.startAt;
            Instant end=input.endAt;
            if (end!=null && (!end.isAfter(start)||!end.isAfter(now.toInstant()))) throw ApiException.invalid();
            long key=transactions.insert(() -> support.insert("""
                    INSERT INTO user_restriction(user_id,type,reason,start_at,end_at,status,created_by,created_at)
                    VALUES(?,?,?,?,?,'ACTIVE',?,?)
                    """,user,type,reason,Timestamp.from(start),end==null?null:Timestamp.from(end),actor,now));
            recordChange(user,key,type,reason,false);
            return ResponseEntity.status(201).body(new Created(Long.toString(key),type,"ACTIVE",start,end));
        }, failure -> {
            support.require("account:limit");
            var active=db.queryForList("""
                    SELECT id FROM user_restriction WHERE user_id=? AND active_type=?
                    AND (end_at IS NULL OR end_at>?)
                    """,Long.class,Inputs.id(id),input.type,support.now());
            if (active.isEmpty()) throw failure;
            return ResponseEntity.status(409).body(Map.of(
                    "code","RESTRICTION_ALREADY_ACTIVE","message","此类限制已存在"));
        });
    }

    @PostMapping("/admin/users/{id}/restrictions/{key}/revoke")
    public ResponseEntity<?> revoke(@PathVariable String id,@PathVariable String key,@RequestBody Reason input) {
        long actor=support.require("account:limit");
        long user=Inputs.id(id), restriction=Inputs.id(key);
        String reason=Inputs.text(input.reason,500,true);
        prepare(user);
        var types=db.queryForList("SELECT type FROM user_restriction WHERE user_id=? AND id=? FOR UPDATE",
                String.class,user,restriction);
        if (types.isEmpty()) throw new ApiException(404,"RESTRICTION_UNAVAILABLE","限制不存在");
        var now=support.now();
        if (db.update("""
                UPDATE user_restriction SET status='REVOKED',revoked_at=?,revoked_by=?
                WHERE id=? AND status='ACTIVE'
                """,now,actor,restriction)==0)
            return ResponseEntity.status(409).body(Map.of("code","RESTRICTION_NOT_ACTIVE","message","限制已失效"));
        recordChange(user,restriction,types.getFirst(),reason,true);
        return ResponseEntity.ok(Map.of("restrictionId",key,"status","REVOKED","revokedAt",now.toInstant()));
    }

    record Audit(String id,String operatorId,String action,String targetType,String targetId,String reason,Instant createdAt) {}

    @GetMapping("/admin/audit-logs")
    public Object logs(@RequestParam(required=false) String operatorId,@RequestParam(required=false) String action,
                       @RequestParam(required=false) String targetType,@RequestParam(required=false) String targetId,
                       @RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int pageSize) {
        support.require("audit:read");
        var paging=new Inputs.Paging(page,pageSize);
        Long actor=operatorId==null?null:Inputs.id(operatorId), target=targetId==null?null:Inputs.id(targetId);
        return paging.result(db.query("""
                SELECT id,operator_id,action,target_type,target_id,reason,created_at FROM admin_audit_log
                WHERE (? IS NULL OR operator_id=?) AND (? IS NULL OR action=?)
                AND (? IS NULL OR target_type=?) AND (? IS NULL OR target_id=?)
                ORDER BY created_at DESC,id DESC LIMIT ? OFFSET ?
                """,(r,n)->new Audit(r.getString(1),r.getString(2),r.getString(3),r.getString(4),
                r.getString(5),r.getString(6),instant(r.getTimestamp(7))),actor,actor,action,action,targetType,targetType,
                target,target,paging.limit(),paging.offset()));
    }
}
