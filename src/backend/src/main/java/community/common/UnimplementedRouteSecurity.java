package community.common;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import tools.jackson.databind.json.JsonMapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;

/** Unimplemented module routes fail closed. Module owners provide explicit, earlier chains. */
@Configuration
public class UnimplementedRouteSecurity {
    @Bean
    @Order(1000)
    SecurityFilterChain unimplementedRoutes(HttpSecurity http) throws Exception {
        return http.sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .csrf(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .authorizeHttpRequests(r -> r.anyRequest().denyAll())
                .exceptionHandling(e -> e.authenticationEntryPoint((req,res,err) -> missing(res))
                        .accessDeniedHandler((req,res,err) -> missing(res))).build();
    }
    private static void missing(HttpServletResponse response) throws IOException {
        response.setStatus(404);
        response.setContentType("application/json;charset=UTF-8");
        response.setHeader("Cache-Control", "no-store");
        JsonMapper.builder().build().writeValue(response.getWriter(),
                new ApiErrorHandler.ErrorResponse("NOT_FOUND", "接口不存在或尚未接入"));
    }
}
