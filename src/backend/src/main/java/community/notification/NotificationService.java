package community.notification;

import community.integration.ForumPorts;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class NotificationService implements ForumPorts.Notifications {
    private final JdbcTemplate db;
    private final Clock clock;

    NotificationService(JdbcTemplate db, Clock clock) {
        this.db=db;
        this.clock=clock;
    }

    record Text(String title,String summary) {}
    private static final Map<String,Text> TASKS=Map.of(
            "ACCEPTED",new Text("跑腿任务有新进展","你的跑腿任务已被接单，点击查看"),
            "SUBMITTED",new Text("跑腿任务有新进展","接单人已提交完成，请及时确认"),
            "CONFIRMED",new Text("跑腿任务有新进展","发布者已确认完成，任务已结束"),
            "CANCEL_REQUESTED",new Text("跑腿取消申请待处理","对方发起了取消申请，请及时处理"),
            "CANCEL_WITHDRAWN",new Text("跑腿取消申请已撤回","对方已撤回取消申请"),
            "CANCEL_RESPONDED",new Text("跑腿取消申请有答复","你的取消申请已有处理结果，点击查看"),
            "CANCEL_TIMEOUT",new Text("跑腿取消申请已超时","取消申请已超时失效，任务继续按原进度进行"),
            "DISPUTE_RESOLVED",new Text("跑腿纠纷已处理","纠纷已结案，点击查看处理结果"));

    private static void require(boolean valid) {
        if (!valid) throw new IllegalArgumentException("Invalid notification event");
    }

    private static long id(String value) {
        require(value!=null && value.matches("[0-9]+"));
        long number=Long.parseLong(value);
        require(number>0);
        return number;
    }

    private static Text render(String event,String type,String target,String key,Map<String,String> data) {
        require(type!=null && event!=null && !event.isBlank() && event.length()<=128 && data!=null
                && data.values().stream().allMatch(v->v!=null));
        if (!"TASK_PROGRESS".equals(type)) id(event);
        return switch(type) {
            case "COMMENT" -> {
                require("POST".equals(target) && data.equals(Map.of("commentId",event,"postId",key)));
                yield new Text("收到新评论","你的帖子有新评论");
            }
            case "CONTACT_REQUEST" -> {
                require(type.equals(target) && event.equals(key) && data.equals(Map.of("requestId",key)));
                yield new Text("新联系申请","你有一条新的联系申请");
            }
            case "REPORT_RESULT" -> {
                require("REPORT".equals(target) && data.size()==2 && key.equals(data.get("reportId"))
                        && data.containsKey("effectiveAction") && Set.of("NONE","VIOLATION_CONFIRMED","CONTENT_REMOVED")
                        .contains(data.get("effectiveAction")));
                yield new Text("举报处理结果","你的举报已处理，可查看处理结论");
            }
            case "ACCOUNT_RESTRICTED","ACCOUNT_RESTORED" -> {
                require("RESTRICTION".equals(target) && data.size()==2 && key.equals(data.get("restrictionId"))
                        && data.containsKey("restrictionType") && Set.of("POST","COMMENT").contains(data.get("restrictionType")));
                yield type.equals("ACCOUNT_RESTORED")?new Text("账号功能已恢复","你的账号限制已解除")
                        :new Text("账号功能受限","你的账号部分功能已被限制，可查看限制理由与期限");
            }
            case "TASK_PROGRESS" -> {
                String kind=data.get("eventKind");
                require("ERRAND".equals(target) && key.equals(data.get("taskId")) && data.size()==2
                        && kind!=null && TASKS.containsKey(kind));
                require(switch(kind) {
                    case "DISPUTE_RESOLVED" -> event.matches("dispute:[1-9][0-9]*:RESOLVED");
                    case "CANCEL_REQUESTED" -> event.matches("cancel:[1-9][0-9]*:PENDING");
                    case "CANCEL_WITHDRAWN" -> event.matches("cancel:[1-9][0-9]*:WITHDRAWN");
                    case "CANCEL_RESPONDED" -> event.matches("cancel:[1-9][0-9]*:(APPROVED|REJECTED)");
                    case "CANCEL_TIMEOUT" -> event.matches("cancel:[1-9][0-9]*:TIMED_OUT");
                    default -> event.matches("task:"+key+":[1-9][0-9]*");
                });
                yield TASKS.get(kind);
            }
            default -> throw new IllegalArgumentException("Unknown notification type");
        };
    }

    @Override
    @Transactional(propagation=Propagation.MANDATORY)
    public void notify(String event,String type,List<Long> users,String target,String key,Map<String,String> payload) {
        require(users!=null && !users.isEmpty() && users.stream().allMatch(u->u!=null && u>0));
        long targetId=id(key);
        Text text=render(event,type,target,key,payload);
        var now=Timestamp.from(clock.instant());
        for (long user:users.stream().distinct().sorted().toList()) {
            // Atomic upsert avoids S->X lock upgrades when several callers replay the same event.
            db.update("""
                    INSERT INTO notification(user_id,type,event_id,title,summary,target_type,target_id,created_at)
                    VALUES(?,?,?,?,?,?,?,?)
                    ON DUPLICATE KEY UPDATE id = id
                    """,user,type,event,text.title,text.summary,target,targetId,now);
            // Locking read sees the committed winner even under MySQL repeatable read.
            var stored=db.query("""
                    SELECT target_type,target_id FROM notification WHERE user_id=? AND type=? AND event_id=? FOR UPDATE
                    """,(rs,n)->new Object[]{rs.getString(1),rs.getLong(2)},user,type,event)
                    .stream().findFirst();
            if (stored.isEmpty() || !target.equals(stored.get()[0]) || targetId!=(Long)stored.get()[1]) {
                throw new DuplicateKeyException("Notification event id is bound to another target");
            }
        }
    }
}
