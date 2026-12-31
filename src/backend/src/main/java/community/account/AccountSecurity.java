package community.account;

import community.common.ApiErrorHandler;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.util.Arrays;
import java.util.stream.Collectors;

@Configuration
class AccountSecurity {
    @Bean
    @Order(5)
    SecurityFilterChain publicAccountActions(HttpSecurity http,
            @Value("${community.allowed-origins}") String allowed) throws Exception {
        var origins = Arrays.stream(allowed.split(",")).map(String::strip)
                .filter(s -> !s.isEmpty()).collect(Collectors.toSet());
        var json = JsonMapper.builder().build();
        // Login, opening and idempotent logout have to check Origin even without a session.
        var originCheck = new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                            FilterChain chain) throws IOException, ServletException {
                response.setHeader("Cache-Control", "no-store");
                if ("POST".equals(request.getMethod()) && !origins.contains(request.getHeader("Origin"))) {
                    response.setStatus(403);
                    response.setContentType("application/json;charset=UTF-8");
                    json.writeValue(response.getWriter(),
                            new ApiErrorHandler.ErrorResponse("INVALID_ORIGIN", "请求来源不合法"));
                    return;
                }
                chain.doFilter(request, response);
            }
        };
        return http.securityMatcher("/community-policy", "/account-verification-codes", "/accounts",
                        "/auth/login", "/auth/logout")
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .csrf(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .addFilterBefore(originCheck, AuthorizationFilter.class)
                .authorizeHttpRequests(r -> r.anyRequest().permitAll()).build();
    }
}
