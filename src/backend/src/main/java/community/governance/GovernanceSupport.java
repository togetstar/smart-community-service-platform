package community.governance;

import community.common.*;
import community.integration.ForumPorts;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Component;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.*;

@Component
record GovernanceSupport(JdbcTemplate db, RequestAccess access, Clock clock, ForumPorts.Notifications notifications) {
    List<String> permissions() {
        return db.queryForList("""
                SELECT DISTINCT p.code FROM user_role u
                JOIN role_permission r ON r.role_id=u.role_id
                JOIN permission p ON p.id=r.permission_id
                WHERE u.user_id=? ORDER BY p.code
                """,String.class,access.required());
    }

    long require(String permission) {
        if (!permissions().contains(permission))
            throw new ApiException(403,"PERMISSION_DENIED","无权进行此操作");
        return access.required();
    }

    Timestamp now() { return Timestamp.from(clock.instant()); }

    long insert(String sql,Object... args) {
        var keys=new GeneratedKeyHolder();
        db.update(connection -> {
            var statement=connection.prepareStatement(sql,new String[]{"id"});
            for (int i=0;i<args.length;i++) statement.setObject(i+1,args[i]);
            return statement;
        },keys);
        return keys.getKey().longValue();
    }

    String audit(String action,String type,long id,String reason,String extra) {
        return Long.toString(insert("""
                INSERT INTO admin_audit_log(operator_id,action,target_type,target_id,reason,created_at,extra_json)
                VALUES(?,?,?,?,?,?,?)
                """,access.required(),action,type,id,reason,now(),extra));
    }

    void send(String event,String type,long recipient,String target,long id,Map<String,String> payload) {
        try {
            notifications.notify(event,type,List.of(recipient),target,Long.toString(id),payload);
        } catch (RuntimeException failure) {
            throw new org.springframework.dao.DataAccessResourceFailureException("Notification write failed",failure);
        }
    }

    static String choice(String value,String... choices) {
        if (value==null || !Arrays.asList(choices).contains(value)) throw ApiException.invalid();
        return value;
    }
}
