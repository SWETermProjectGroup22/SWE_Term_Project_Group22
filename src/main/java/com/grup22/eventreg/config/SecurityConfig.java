package com.grup22.eventreg.config;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;

import java.nio.charset.StandardCharsets;

/**
 * EVR-35 / SR-15 (ADR-003): HTTP Basic login with a fixed set of in-memory demo users.
 *
 * A request without a valid login is rejected with 401 and the SR-14 error body
 * {"code": "UNAUTHENTICATED", "message"}. The health check stays open for the deploy check (NFR-3).
 * The API is stateless: no session and no CSRF token, because no browser forms use it (ADR-003).
 * Role rules (403 FORBIDDEN) are the next TDD cycle of EVR-35.
 */
@Configuration
public class SecurityConfig {

    static final String UNAUTHENTICATED_BODY =
            "{\"code\":\"UNAUTHENTICATED\",\"message\":\"A valid login is required\"}";

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        AuthenticationEntryPoint unauthenticated = (request, response, exception) -> {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.getWriter().write(UNAUTHENTICATED_BODY);
        };

        http
                .csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/actuator/health", "/actuator/health/**", "/error").permitAll()
                        .anyRequest().authenticated())
                .httpBasic(basic -> basic.authenticationEntryPoint(unauthenticated))
                .exceptionHandling(ex -> ex.authenticationEntryPoint(unauthenticated));
        return http.build();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    /**
     * Demo users with synthetic ids (no personal data). The shared demo password comes from the
     * environment (DEMO_PASSWORD, see .env.example); the default is only for local runs and tests.
     */
    @Bean
    UserDetailsService users(PasswordEncoder encoder, @Value("${app.security.demo-password}") String password) {
        String hash = encoder.encode(password);
        return new InMemoryUserDetailsManager(
                User.withUsername("ORG-01").password(hash).roles("ORGANIZER").build(),
                User.withUsername("ORG-02").password(hash).roles("ORGANIZER").build(),
                User.withUsername("S-0001").password(hash).roles("STUDENT").build(),
                User.withUsername("S-0002").password(hash).roles("STUDENT").build(),
                User.withUsername("S-0003").password(hash).roles("STUDENT").build());
    }
}
