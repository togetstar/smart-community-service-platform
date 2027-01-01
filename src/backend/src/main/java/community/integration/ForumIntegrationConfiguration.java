package community.integration;

import community.common.Digests;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;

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

            public ForumPorts.MinimalAccount minimalAccount(long userId) {
                String name = jdbc.sql("SELECT nickname FROM user_account WHERE id = :id")
                        .param("id", userId).query(String.class).single();
                return new ForumPorts.MinimalAccount(Long.toString(userId), name);
            }

            public Map<String, Object> namedAuthor(long userId) {
                var account = minimalAccount(userId);
                return Map.of("kind", "NAMED", "userId", account.userId(), "displayName", account.nickname());
            }
        };
    }
}
