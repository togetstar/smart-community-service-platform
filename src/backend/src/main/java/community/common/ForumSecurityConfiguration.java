package community.common;

import community.integration.ForumPorts;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Configuration// 论坛安全配置
public class ForumSecurityConfiguration {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Bean
    @org.springframework.core.annotation.Order(10)
    SecurityFilterChain forumSecurity(HttpSecurity http, ForumPorts.Accounts accounts,
                                      @Value("${community.allowed-origins}") String allowedOrigins) throws Exception {
        var origins = Arrays.stream(allowedOrigins.split(",")).map(String::strip)
                .filter(origin -> !origin.isEmpty()).collect(Collectors.toUnmodifiableSet());
        return http.securityMatcher("/boards", "/posts", "/posts/**", "/comments/**",
                        "/reports", "/me/reports/**", "/me/restrictions/current", "/me/permissions",
                        "/me/notifications/**",
                        "/admin/posts/**", "/admin/reports/**", "/admin/users/**", "/admin/boards/**", "/admin/audit-logs",
                        "/errands", "/errands/**", "/cancellations/**", "/disputes/**", "/me/errands",
                        "/admin/errands/**", "/admin/errand-disputes", "/admin/errand-disputes/**",
                        "/me/profile", "/me/posts", "/me/favorites", "/me/pet", "/me/pet/check-ins")
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .csrf(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((request, response, error) ->
                                respond(response, 401, "AUTH_REQUIRED", "请登录后重试"))
                        .accessDeniedHandler((request, response, error) ->
                                respond(response, 403, "PERMISSION_DENIED", "无权进行此操作")))
                .addFilterAfter(new CookieIdentityFilter(accounts, origins), SecurityContextHolderFilter.class)
                .authorizeHttpRequests(routes -> routes
                        .requestMatchers(HttpMethod.GET, "/boards", "/posts", "/posts/{postId}").permitAll()
                        .anyRequest().authenticated())
                .build();
    }

    private static void respond(HttpServletResponse response, int status, String code, String message) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json;charset=UTF-8");
        if (!response.containsHeader("Cache-Control")) response.setHeader("Cache-Control", "no-store");
        JSON.writeValue(response.getWriter(), new ApiErrorHandler.ErrorResponse(code, message));
    }

    private static final class CookieIdentityFilter extends OncePerRequestFilter {
        private static final Set<String> WRITES = Set.of("POST", "PUT", "PATCH", "DELETE");
        private final ForumPorts.Accounts accounts;
        private final Set<String> origins;

        CookieIdentityFilter(ForumPorts.Accounts accounts, Set<String> origins) {
            this.accounts = accounts;
            this.origins = origins;
        }

        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                throws ServletException, IOException {
            String uri=request.getRequestURI();
            String contextPath=request.getContextPath();
            String path=contextPath.isEmpty()?uri:uri.substring(contextPath.length());
            if (path.startsWith("/me/") || path.startsWith("/admin/")) {
                response.setHeader("Cache-Control","private, no-store");
            }
            Cookie[] cookies = request.getCookies();
            String token = cookies == null ? null : Arrays.stream(cookies)
                    .filter(cookie -> "community_session".equals(cookie.getName()))
                    .map(Cookie::getValue).findFirst().orElse(null);
            var actor = accounts.currentUser(token);
            if (actor.isPresent()) {
                String origin = request.getHeader("Origin");
                if (WRITES.contains(request.getMethod()) && (origin == null || !origins.contains(origin))) {
                    respond(response, 403, "INVALID_ORIGIN", "请求来源不合法");
                    return;
                }
                var context = SecurityContextHolder.createEmptyContext();
                context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(actor.get(), null, List.of()));
                SecurityContextHolder.setContext(context);
            }
            chain.doFilter(request, response);
        }
    }
}
