package portfolio.workflow;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.filter.OncePerRequestFilter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.Set;

@Configuration
class ApiSecurity {
    private record Actor(String id, String role, String key) {
        boolean matches(String candidate) {
            return MessageDigest.isEqual(key.getBytes(StandardCharsets.UTF_8),
                    candidate.getBytes(StandardCharsets.UTF_8));
        }
    }

    @Bean
    SecurityFilterChain endpoints(HttpSecurity http,
            @Value("${demo.alice-key}") String alice, @Value("${demo.bob-key}") String bob,
            @Value("${demo.reviewer-key}") String reviewer, @Value("${demo.auditor-key}") String auditor) throws Exception {
        var actors = List.of(new Actor("alice", "REQUESTER", alice), new Actor("bob", "REQUESTER", bob),
                new Actor("reviewer", "REVIEWER", reviewer), new Actor("auditor", "AUDITOR", auditor));
        if (actors.stream().anyMatch(actor -> actor.key().length() < 24) ||
                Set.copyOf(List.of(alice, bob, reviewer, auditor)).size() != 4) {
            throw new IllegalStateException("Demo bearer keys must be distinct and at least 24 characters");
        }
        return http
            // Explicit Authorization header only; no session cookies or browser Basic auth.
            .csrf(csrf -> csrf.disable())
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .requestCache(cache -> cache.disable())
            .authorizeHttpRequests(auth -> auth
                .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                .requestMatchers("/actuator/health").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/requests").hasRole("REQUESTER")
                .requestMatchers(HttpMethod.POST, "/api/requests/*/decision").hasRole("REVIEWER")
                .requestMatchers(HttpMethod.GET, "/api/requests/**").hasAnyRole("REQUESTER", "REVIEWER", "AUDITOR")
                .anyRequest().denyAll())
            .exceptionHandling(errors -> errors
                .authenticationEntryPoint((request, response, error) -> problem(response, 401, "Authentication required"))
                .accessDeniedHandler((request, response, error) -> problem(response, 403, "Access denied")))
            .addFilterBefore(new OncePerRequestFilter() {
                @Override
                protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                        FilterChain chain) throws ServletException, IOException {
                    String header = request.getHeader("Authorization");
                    if (header != null && header.startsWith("Bearer ") && header.length() <= 512) {
                        String key = header.substring(7);
                        for (Actor actor : actors) {
                            if (actor.matches(key)) {
                                var auth = UsernamePasswordAuthenticationToken.authenticated(actor.id(), null,
                                        List.of(new SimpleGrantedAuthority("ROLE_" + actor.role())));
                                SecurityContextHolder.getContext().setAuthentication(auth);
                                break;
                            }
                        }
                    }
                    chain.doFilter(request, response);
                }
            }, UsernamePasswordAuthenticationFilter.class).build();
    }

    private static void problem(HttpServletResponse response, int status, String title) throws IOException {
        response.setStatus(status);
        response.setContentType("application/problem+json");
        response.getWriter().write("{\"status\":" + status + ",\"title\":\"" + title + "\"}");
    }
}
