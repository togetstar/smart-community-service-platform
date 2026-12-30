package community.integration;

import community.common.Digests;
import community.common.Inputs;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;
import java.sql.Timestamp;
import java.util.Map;
import java.util.Optional;

/**
 * Thin integration adapters for the agreed shared schema. Replace with the
 * owning modules' application interfaces when those modules are implemented.
 */
@Configuration
public class ForumIntegrationConfiguration {
    @Bean
    @ConditionalOnMissingBean(ForumPorts.Accounts.class)
    ForumPorts.Accounts forumAccounts(JdbcClient jdbc, Clock clock) {
        return new ForumPorts.Accounts() {
            public Optional<Long> currentUser(String token) {
                if (token == null || token.isBlank()) return Optional.empty();
                return jdbc.sql("""
                        SELECT user_id FROM auth_session
                        WHERE token_digest = :digest AND status = 'ACTIVE' AND expires_at > :now
                        """).param("digest", Digests.sha256(token)).param("now", Timestamp.from(clock.instant()))
                        .query(Long.class).optional();
            }

            public Map<String, Object> namedAuthor(long userId) {
                String name = jdbc.sql("SELECT nickname FROM user_account WHERE id = :id")
                        .param("id", userId).query(String.class).single();
                return Map.of("kind", "NAMED", "userId", Long.toString(userId), "displayName", name);
            }
        };
    }

    @Bean
    @ConditionalOnMissingBean(ForumPorts.Notifications.class)
    ForumPorts.Notifications forumNotifications(JdbcClient jdbc, Clock clock) {
        return (eventId, type, recipientIds, targetType, targetId, payload) -> {
            if (!TransactionSynchronizationManager.isActualTransactionActive()) {
                throw new IllegalStateException("Comment notification requires the caller transaction");
            }
            // Temporary M4 adapter. Join the caller transaction just like M3.
            String title = switch (type) {
                case "REPORT_RESULT" -> "举报已有处理结果";
                case "ACCOUNT_RESTRICTED" -> "账号权限已受限";
                case "ACCOUNT_RESTORED" -> "账号权限已恢复";
                default -> null;
            };
            if (title != null) {
                String expected = type.equals("REPORT_RESULT") ? "REPORT" : "RESTRICTION";
                if (!expected.equals(targetType) || recipientIds.size()!=1) throw new IllegalArgumentException();
                Inputs.id(eventId);
                jdbc.sql("""
                        INSERT INTO notification(user_id,type,event_id,title,summary,target_type,target_id,created_at)
                        VALUES(?,?,?,?,?,?,?,?)
                        """).params(recipientIds.getFirst(),type,eventId,title,title,targetType,
                                Inputs.id(targetId),Timestamp.from(clock.instant())).update();
                return;
            }
            if (!"COMMENT".equals(type) || !"POST".equals(targetType)
                    || recipientIds == null || recipientIds.isEmpty()
                    || recipientIds.stream().anyMatch(id -> id == null || id <= 0)) {
                throw new IllegalArgumentException("Invalid comment notification");
            }
            Inputs.id(eventId);
            long postId=Inputs.id(targetId);
            if (!Map.of("commentId",eventId,"postId",targetId).equals(payload)) {
                throw new IllegalArgumentException("Invalid comment notification payload");
            }
            for (long recipientId : recipientIds.stream().distinct().sorted().toList()) {
                writeCommentNotification(jdbc,clock,recipientId,eventId,postId);
            }
        };
    }

    private void writeCommentNotification(JdbcClient jdbc,Clock clock,long recipientId,String eventId,long postId) {
            try {
                jdbc.sql("""
                        INSERT INTO notification(user_id,type,event_id,title,summary,target_type,target_id,created_at)
                        VALUES(:user,'COMMENT',:event,'收到新评论','你的帖子有新评论','POST',:post,:now)
                        """).param("user", recipientId).param("event", eventId)
                        .param("post", postId).param("now", Timestamp.from(clock.instant())).update();
            } catch (DuplicateKeyException error) {
                boolean sameTarget = jdbc.sql("""
                        SELECT id FROM notification WHERE user_id=:user AND type='COMMENT'
                        AND event_id=:event AND target_type='POST' AND target_id=:post FOR UPDATE
                        """).param("user", recipientId).param("event", eventId).param("post", postId)
                        .query(Long.class).optional().isPresent();
                if (!sameTarget) throw error;
            }
    }
}
