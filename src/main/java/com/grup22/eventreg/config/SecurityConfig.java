package com.grup22.eventreg.config;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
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
import org.springframework.security.web.access.AccessDeniedHandler;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * EVR-35 / SR-15 (ADR-003): HTTP Basic login with a fixed set of in-memory demo users.
 *
 * A request without a valid login is rejected with 401 and the SR-14 error body
 * {"code": "UNAUTHENTICATED", "message"}. A logged-in user whose role is not allowed for the
 * endpoint, or who calls a path that is not in the role table, is rejected with 403 and
 * {"code": "FORBIDDEN", "message"} (deny by default). The health check stays open for the deploy
 * check (NFR-3). The API is stateless: no session and no CSRF token, because no browser forms use it
 * (ADR-003). Ownership (SR-7) is checked in the service layer, not here.
 */
@Configuration
public class SecurityConfig {

    private static final String ORGANIZER = "ORGANIZER";
    private static final String STUDENT = "STUDENT";

    static final String UNAUTHENTICATED_BODY =
            "{\"code\":\"UNAUTHENTICATED\",\"message\":\"A valid login is required\"}";
    static final String FORBIDDEN_BODY =
            "{\"code\":\"FORBIDDEN\",\"message\":\"Your role is not allowed to do this\"}";

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        AuthenticationEntryPoint unauthenticated = (request, response, exception) ->
                writeError(response, HttpServletResponse.SC_UNAUTHORIZED, UNAUTHENTICATED_BODY);
        AccessDeniedHandler forbidden = (request, response, exception) ->
                writeError(response, HttpServletResponse.SC_FORBIDDEN, FORBIDDEN_BODY);

        http
                .csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                // Role table of EVR-35 (SR-15). Anything not listed is denied.
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/actuator/health", "/actuator/health/**", "/error").permitAll()
                        // EVR-60: Swagger UI and the OpenAPI description only describe the API; calling
                        // the API from Swagger UI still needs a login and the rows below.
                        .requestMatchers("/v3/api-docs", "/v3/api-docs/**", "/swagger-ui.html", "/swagger-ui/**").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/events").hasRole(ORGANIZER)
                        .requestMatchers(HttpMethod.GET, "/api/events/{eventId}").hasAnyRole(ORGANIZER, STUDENT)
                        .requestMatchers(HttpMethod.GET, "/api/events/{eventId}/summary").hasRole(ORGANIZER)
                        .requestMatchers(HttpMethod.POST, "/api/events/{eventId}/extra-places/open").hasRole(ORGANIZER)
                        .requestMatchers(HttpMethod.POST, "/api/events/{eventId}/registrations").hasAnyRole(ORGANIZER, STUDENT)
                        .requestMatchers(HttpMethod.GET, "/api/events/{eventId}/registrations").hasRole(ORGANIZER)
                        .requestMatchers(HttpMethod.POST, "/api/registrations/{registrationId}/cancel").hasAnyRole(ORGANIZER, STUDENT)
                        .requestMatchers(HttpMethod.POST, "/api/registrations/{registrationId}/attendance").hasRole(ORGANIZER)
                        .requestMatchers(HttpMethod.POST, "/api/registrations/{registrationId}/role-holder").hasRole(ORGANIZER)
                        .anyRequest().denyAll())
                .httpBasic(basic -> basic.authenticationEntryPoint(unauthenticated))
                .exceptionHandling(ex -> ex.authenticationEntryPoint(unauthenticated).accessDeniedHandler(forbidden));
        return http.build();
    }

    /** Writes the SR-14 error body {"code", "message"} for errors raised before a controller is reached. */
    private static void writeError(HttpServletResponse response, int status, String body) throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write(body);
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
                User.withUsername("ORG-01").password(hash).roles(ORGANIZER).build(),
                User.withUsername("ORG-02").password(hash).roles(ORGANIZER).build(),
                User.withUsername("S-0001").password(hash).roles(STUDENT).build(),
                User.withUsername("S-0002").password(hash).roles(STUDENT).build(),
                User.withUsername("S-0003").password(hash).roles(STUDENT).build());
    }
}
