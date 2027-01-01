package community.integration;

import java.util.List;
import java.util.Map;
import java.util.Optional;

public final class ForumPorts {
    private ForumPorts() {}

    public record MinimalAccount(String userId, String nickname) {}

    public interface Accounts {
        MinimalAccount minimalAccount(long userId);
        Optional<Long> currentUser(String token);
        Map<String, Object> namedAuthor(long userId);
    }

    public interface Governance {
        boolean restricted(long userId, String type);
        boolean restrictedReadOnly(long userId, String type);
        String generateAlias();
        Map<String, Object> projectAnonymousAuthor(String alias);
    }

    public interface Notifications {
        void notify(String eventId, String type, List<Long> recipientIds, String targetType,
                    String targetId, Map<String, String> payload);
    }
}
