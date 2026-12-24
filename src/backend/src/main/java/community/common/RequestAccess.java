package community.common;

import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

@Component
public class RequestAccess {
    public Long optional() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.isAuthenticated() && auth.getPrincipal() instanceof Long userId ? userId : null;
    }

    public long required() {
        Long actor = optional();
        if (actor == null) throw new ApiException(401, "AUTH_REQUIRED", "请登录后重试");
        return actor;
    }
}
