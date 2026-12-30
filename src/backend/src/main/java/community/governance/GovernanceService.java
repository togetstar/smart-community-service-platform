package community.governance;

import community.integration.ForumPorts;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.util.Map;

@Service
public class GovernanceService implements ForumPorts.Governance {
    private static final String ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";
    private final RestrictionService restrictions;
    private final SecureRandom random = new SecureRandom();

    public GovernanceService(RestrictionService restrictions) {
        this.restrictions = restrictions;
    }

    @Override
    public boolean restricted(long userId, String type) {
        return restrictions.currentRestriction(userId, type).isPresent();
    }

    @Override
    public boolean restrictedReadOnly(long userId, String type) {
        return restrictions.activeRestriction(userId, type).isPresent();
    }

    @Override
    public String generateAlias() {
        var alias = new StringBuilder("匿名用户-");
        for (int i = 0; i < 4; i++) alias.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        return alias.toString();
    }

    @Override
    public Map<String, Object> projectAnonymousAuthor(String alias) {
        return Map.of("kind", "ANONYMOUS",
                "displayName", alias == null || alias.isBlank() ? "匿名用户" : alias);
    }
}
