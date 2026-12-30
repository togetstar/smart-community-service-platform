package community.notification;

import community.common.ApiException;
import community.common.Inputs;
import community.common.RequestAccess;
import community.post.PostService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.jdbc.BadSqlGrammarException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.Set;

@RestController
@RequestMapping("/me/notifications")
public class NotificationController {
    private final JdbcTemplate db;
    private final RequestAccess access;
    private final Clock clock;
    private final PostService posts;

    NotificationController(JdbcTemplate db,RequestAccess access,Clock clock,PostService posts) {
        this.db=db;
        this.access=access;
        this.clock=clock;
        this.posts=posts;
    }

    record Item(String id,String type,String title,String summary,Instant readAt,boolean isRead,Instant createdAt) {}
    record Receipt(String id,Instant readAt,boolean isRead) {}
    record Target(String targetType,String targetId) {}

    private static ApiException missing() {
        return new ApiException(404,"NOTIFICATION_UNAVAILABLE","通知不存在或不可访问");
    }

    private static int number(String value,int fallback) {
        if (value==null) return fallback;
        long parsed=Inputs.id(value);
        if (parsed>Integer.MAX_VALUE) throw ApiException.invalid();
        return (int)parsed;
    }

    @GetMapping
    public Inputs.Page<Item> list(HttpServletRequest request) {
        Inputs.queryKeys(request,Set.of("page","pageSize"));
        var page=new Inputs.Paging(number(request.getParameter("page"),1),number(request.getParameter("pageSize"),20));
        return page.result(db.query("""
                SELECT id,type,title,summary,read_at,created_at FROM notification WHERE user_id=?
                ORDER BY created_at DESC,id DESC LIMIT ? OFFSET ?
                """,(rs,n)->{
            var read=rs.getTimestamp("read_at");
            return new Item(rs.getString("id"),rs.getString("type"),rs.getString("title"),rs.getString("summary"),
                    read==null?null:read.toInstant(),read!=null,rs.getTimestamp("created_at").toInstant());
        },access.required(),page.limit(),page.offset()));
    }

    @PostMapping("/{id}/read")
    @Transactional
    public Receipt read(@PathVariable String id,HttpServletRequest request,@RequestBody(required=false) byte[] body) {
        Inputs.queryKeys(request,Set.of());
        Inputs.requireNoBody(body);
        long user=access.required(), key=Inputs.id(id);
        db.update("UPDATE notification SET read_at=? WHERE id=? AND user_id=? AND read_at IS NULL",
                Timestamp.from(clock.instant()),key,user);
        return db.query("""
                SELECT id,read_at FROM notification WHERE id=? AND user_id=? FOR UPDATE
                """,(rs,n)->new Receipt(rs.getString("id"),rs.getTimestamp("read_at").toInstant(),true),key,user)
                .stream().findFirst().orElseThrow(NotificationController::missing);
    }

    @GetMapping("/{id}/target")
    public Target target(@PathVariable String id,HttpServletRequest request) {
        Inputs.queryKeys(request,Set.of());
        long user=access.required();
        var result=db.query("""
                SELECT target_type,target_id FROM notification WHERE id=? AND user_id=?
                """,(rs,n)->new Target(rs.getString(1),rs.getString(2)),Inputs.id(id),user)
                .stream().findFirst().orElseThrow(NotificationController::missing);
        long key=Inputs.id(result.targetId);
        boolean allowed=switch(result.targetType) {
            case "POST" -> posts.batchGetPublicSummaries(java.util.List.of(key)).containsKey(key);
            case "REPORT" -> exists("SELECT id FROM report WHERE id=? AND reporter_id=?",key,user);
            case "RESTRICTION" -> exists("SELECT id FROM user_restriction WHERE id=? AND user_id=?",key,user);
            case "ERRAND" -> exists("SELECT id FROM errand_task WHERE id=? AND (publisher_id=? OR acceptor_id=?)",
                    key,user,user);
            case "CONTACT_REQUEST" -> contact(key,user);
            default -> false;
        };
        if (!allowed) throw new ApiException(404,"TARGET_UNAVAILABLE","目标已失效或不可访问");
        return result;
    }

    private boolean exists(String sql,Object... params) {
        return !db.queryForList(sql,Long.class,params).isEmpty();
    }

    private boolean contact(long id,long user) {
        try {
            return exists("SELECT id FROM contact_request WHERE id=? AND recipient_id=?",id,user);
        } catch (BadSqlGrammarException e) {
            // M5 may not have installed its table yet. Do not mask other SQL failures.
            if ("42S02".equals(e.getSQLException().getSQLState())) return false;
            throw e;
        }
    }
}
