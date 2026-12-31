package community.governance;

import community.common.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import java.util.*;
import static community.governance.GovernanceSupport.choice;

import community.integration.*;
import community.post.PostService;
import community.interaction.InteractionService;

@RestController
@Transactional
public class ReportController {
    private final GovernanceSupport support;
    private final JdbcTemplate db;
    private final PostService posts;
    private final InteractionService comments;

    ReportController(GovernanceSupport support,PostService posts,InteractionService comments) {
        this.support=support;
        this.db=support.db();
        this.posts=posts;
        this.comments=comments;
    }

    record Submission(String targetType,String targetId,String reason,String detail) {}
    record Decision(String action,String conclusion,String reason) {}
    record Report(String id,String type,long target,long reporter,String reason,String detail,
                  String action,String conclusion,String operator,java.time.Instant created,java.time.Instant processed) {
        String status() { return action==null?"PENDING":action.equals("NONE")?"REJECTED":"UPHELD"; }
    }

    @PostMapping("/reports")// 提交举报
    public ResponseEntity<?> submit(@RequestBody Submission input) {
        long user=support.access().required();
        String type=choice(input.targetType,"POST","COMMENT");
        long id=Inputs.id(input.targetId);
        String reason=choice(input.reason,"SPAM","ABUSE","PORNOGRAPHY","INFRINGEMENT","OTHER");
        String detail=input.detail==null || input.detail.isBlank()?null:Inputs.text(input.detail,500,true);
        if ("OTHER".equals(reason) && detail==null) throw ApiException.invalid();
        // Serialize this reporter's submissions before taking a consistent snapshot.
        db.queryForObject("SELECT id FROM user_account WHERE id=? FOR UPDATE",Long.class,user);
        var target=(type.equals("POST")?posts.getModerationTarget(id):comments.getModerationTarget(id))
                .orElseThrow(()->new ApiException(404,"TARGET_UNAVAILABLE","内容不存在"));
        if ("DELETED".equals(target.status())) throw new ApiException(400,"TARGET_NOT_REPORTABLE","内容已删除");
        if (target.authorId()==user) throw new ApiException(400,"TARGET_SELF_REPORT_NOT_ALLOWED","不能举报自己的内容");
        var existing=pendingReports(user,type,id);
        if (!existing.isEmpty()) return ResponseEntity.ok(Map.of("reportId",existing.getFirst(),"duplicate",true));
        try {
            long key=support.insert("""
                    INSERT INTO report(reporter_id,target_type,target_id,reason,detail,created_at) VALUES(?,?,?,?,?,?)
                    """,user,type,id,reason,detail,support.now());
            return ResponseEntity.status(201).body(Map.of("reportId",Long.toString(key)));
        } catch (DuplicateKeyException duplicate) {
            var raced=pendingReportsForUpdate(user,type,id);
            if (raced.isEmpty()) throw duplicate;
            return ResponseEntity.ok(Map.of("reportId",raced.getFirst(),"duplicate",true));
        }
    }

    private List<String> pendingReports(long user,String type,long target) {
        return db.queryForList("""
                SELECT id FROM report WHERE reporter_id=? AND target_type=? AND target_id=? AND pending_key=1
                """,String.class,user,type,target);
    }

    private List<String> pendingReportsForUpdate(long user,String type,long target) {
        return db.queryForList("""
                SELECT id FROM report WHERE reporter_id=? AND target_type=? AND target_id=? AND pending_key=1
                FOR UPDATE
                """,String.class,user,type,target);
    }
// 举报记录行映射器
    private static final org.springframework.jdbc.core.RowMapper<Report> ROW=(r,n)->new Report(
            r.getString("id"),r.getString("target_type"),r.getLong("target_id"),r.getLong("reporter_id"),
            r.getString("reason"),r.getString("detail"),r.getString("action"),r.getString("conclusion"),
            r.getString("operator_id"),r.getTimestamp("created_at").toInstant(),
            r.getTimestamp("processed_at")==null?null:r.getTimestamp("processed_at").toInstant());
// 举报记录查找器
    private Report find(String id,boolean admin,boolean lock) {
        String sql="SELECT * FROM report WHERE id=?"+(admin?"":" AND reporter_id=?")+(lock?" FOR UPDATE":"");
        Object[] args=admin?new Object[]{Inputs.id(id)}:new Object[]{Inputs.id(id),support.access().required()};
        return db.query(sql,ROW,args).stream().findFirst()
                .orElseThrow(()->new ApiException(404,"REPORT_UNAVAILABLE","举报记录不存在"));
    }
// 举报记录视图
    private List<Map<String,Object>> views(List<Report> rows,boolean admin) {
        var postIds=rows.stream().filter(r->r.type.equals("POST")).map(Report::target).distinct().toList();
        var commentIds=rows.stream().filter(r->r.type.equals("COMMENT")).map(Report::target).distinct().toList();
        Map<Long,ModerationTarget> p=postIds.isEmpty()?Map.of():posts.batchGetModerationTargets(postIds);
        Map<Long,ModerationTarget> c=commentIds.isEmpty()?Map.of():comments.batchGetModerationTargets(commentIds);
        return rows.stream().map(r->{
            var t=(r.type.equals("POST")?p:c).get(r.target);
            boolean visible=t!=null && ("VISIBLE".equals(t.status()) || admin && "HIDDEN".equals(t.status()));
            Map<String,Object> target=new LinkedHashMap<>();
            target.put("type",r.type);
            target.put("id",Long.toString(r.target));
            target.put("available",visible);
            target.put("summary",visible?t.summary():"内容已不可见");
            Map<String,Object> result=new LinkedHashMap<>();
            if (admin) {
                result.put("reporterId",Long.toString(r.reporter));
                result.put("operatorId",r.operator);
                target.put("status",t==null?"DELETED":t.status());
                target.put("anonymous",t!=null && t.anonymous());
                target.put("anonymousAlias",t==null?null:t.anonymousAlias());
            }
            result.put("id",r.id);
            result.put("target",target);
            result.put("reason",r.reason);
            result.put("detail",r.detail);
            result.put("status",r.status());
            result.put("action",r.action);
            result.put("conclusion",r.conclusion);
            result.put("createdAt",r.created);
            result.put("processedAt",r.processed);
            return result;
        }).toList();
    }

    @GetMapping("/me/reports/{id}")// 获取我的举报记录详情
    public Object mine(@PathVariable String id) { return views(List.of(find(id,false,false)),false).getFirst(); }

    @GetMapping("/admin/reports/{id}")// 获取举报记录详情
    public Object detail(@PathVariable String id) {
        support.require("report:handle");
        return views(List.of(find(id,true,false)),true).getFirst();
    }

    @GetMapping("/me/reports")// 获取我的举报记录列表
    public Object mine(@RequestParam(required=false) String status,@RequestParam(defaultValue="1") int page,
                       @RequestParam(defaultValue="20") int pageSize) {
        return list(false,status,new Inputs.Paging(page,pageSize));
    }

    @GetMapping("/admin/reports")// 获取举报记录队列
    public Object queue(@RequestParam(defaultValue="PENDING") String status,@RequestParam(defaultValue="1") int page,
                        @RequestParam(defaultValue="20") int pageSize) {
        support.require("report:handle");
        return list(true,status,new Inputs.Paging(page,pageSize));
    }
// 举报记录列表器

    private Object list(boolean admin,String status,Inputs.Paging page) {
        String filter=status==null?"":switch(status) {
            case "PENDING" -> " AND action IS NULL";
            case "UPHELD" -> " AND action<>'NONE'";
            case "REJECTED" -> " AND action='NONE'";
            default -> throw ApiException.invalid();
        };
        var args=new ArrayList<Object>();
        if (!admin) args.add(support.access().required());
        args.add(page.limit());
        args.add(page.offset());
        var rows=db.query("SELECT * FROM report WHERE "+(admin?"1=1":"reporter_id=?")+filter+
                " ORDER BY created_at DESC,id DESC LIMIT ? OFFSET ?",ROW,args.toArray());
        return page.result(views(rows,admin));
    }

    @PostMapping("/admin/reports/{id}/handle")// 处理举报记录
    public Object handle(@PathVariable String id,@RequestBody Decision input) {
        long actor=support.require("report:handle");
        String action=choice(input.action,"NONE","VIOLATION_CONFIRMED","CONTENT_REMOVED");
        // 验证决策操作和结论
        String conclusion=Inputs.text(input.conclusion,500,true);
        String reason=Inputs.text(input.reason,500,true);
        // 查找举报记录并检查是否已处理
        var report=find(id,true,true);
        if (report.action!=null) throw new ApiException(409,"REPORT_ALREADY_HANDLED","举报已处理");
        if (action.equals("CONTENT_REMOVED")) {
            var result=report.type.equals("POST")?posts.hide(report.target,actor,reason)
                    :comments.hideComment(report.target,actor,reason);
            if (result.finalStatus()!=HideResult.Status.HIDDEN) action="VIOLATION_CONFIRMED";
        }
        var now=support.now();
        db.update("UPDATE report SET action=?,conclusion=?,operator_id=?,processed_at=? WHERE id=?",
                action,conclusion,actor,now,Inputs.id(id));
        String status=action.equals("NONE")?"REJECTED":"UPHELD";
        String event=support.audit("REPORT_"+status,"REPORT",Inputs.id(id),reason,null);
        if (action.equals("CONTENT_REMOVED")) support.audit("CONTENT_HIDE",report.type,report.target,reason,null);
        support.send(event,"REPORT_RESULT",report.reporter,"REPORT",Inputs.id(id),
                Map.of("reportId",report.id,"effectiveAction",action));
        return Map.of("reportId",report.id,"status",status,"action",action,"processedAt",now.toInstant());
    }
}
