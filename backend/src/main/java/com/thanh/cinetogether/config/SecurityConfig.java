package com.thanh.cinetogether.config;

import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import com.thanh.cinetogether.identity.ProfileProvisioner;

import tools.jackson.databind.json.JsonMapper;

/**
 * Baseline HTTP security for a stateless, bearer-token-only API: every request needs a valid Supabase JWT in the
 * {@code Authorization} header, plus CORS so the browser frontend can call the API. The only public routes are the
 * catalog reads ({@code GET} home, movie list and movie details); playback and everything else need a token.
 * {@code CatalogAccessRulesTests} is the table of these rules. Public rooms add their own rules with that feature.
 * <p>
 * Stateless means the server creates no {@code HttpSession} and sets no cookie, not even for rejected anonymous
 * requests. {@code STATELESS} stops the rejected request from being saved in a session, and CSRF protection is
 * disabled because its default token repository creates a session on state-changing requests; it is also pointless
 * here, since the browser never attaches a bearer token on its own. Both settings must be revisited together if
 * cookie-based authentication is ever introduced. {@code BearerOnlySecurityTests} and
 * {@code AnonymousHttpRequestTests} guard this behaviour.
 * <p>
 * A missing or invalid token is answered by {@link ProblemJsonAuthenticationEntryPoint}: 401 with the
 * {@code application/problem+json} body of {@code docs/design/api.md} §1.2 and the standard Bearer challenge header.
 */
@Configuration(proxyBeanMethods = false)
class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, JsonMapper jsonMapper,
            ProfileProvisioner profileProvisioner) {
        return http
                .cors(Customizer.withDefaults())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                // See the class Javadoc: re-enable CSRF if cookie-based authentication (for example a BFF) is added.
                .csrf(csrf -> csrf.disable())
                .addFilterAfter(new ProfileProvisioningFilter(profileProvisioner, jsonMapper), BearerTokenAuthenticationFilter.class)
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers(HttpMethod.GET, "/api/v1/catalog/home", "/api/v1/movies",
                                "/api/v1/movies/*/*").permitAll()
                        // The public rooms are open to visitors without an account, for reading only. Joining a room still needs a token.
                        .requestMatchers(HttpMethod.GET, "/api/v1/public-rooms", "/api/v1/public-rooms/*").permitAll()
                        // The most watched movies: the count of people per movie, nothing about who they are.
                        .requestMatchers(HttpMethod.GET, "/api/v1/trending").permitAll()
                        // The room WebSocket handshake carries no token (a browser cannot send one with it): the first message, AUTH, is
                        // checked against the same keys. The origins allowed to open it are restricted in WebSocketConfig.
                        .requestMatchers(HttpMethod.GET, "/ws/rooms/*").permitAll()
                        // The hosting platform's health check has no token. Only the status is public. Uptime
                        // monitors usually probe with HEAD, so it is allowed next to GET.
                        .requestMatchers(HttpMethod.GET, "/actuator/health").permitAll()
                        .requestMatchers(HttpMethod.HEAD, "/actuator/health").permitAll()
                        // Liveness says only that the process is alive, never whether the database answers: it is the check the platform
                        // restarts the service by, and a restart does not cure a database that hiccups.
                        .requestMatchers(HttpMethod.GET, "/actuator/health/liveness").permitAll()
                        .requestMatchers(HttpMethod.HEAD, "/actuator/health/liveness").permitAll()
                        .anyRequest().authenticated())
                .oauth2ResourceServer(oauth2 -> oauth2
                        .authenticationEntryPoint(new ProblemJsonAuthenticationEntryPoint(jsonMapper))
                        .jwt(Customizer.withDefaults()))
                .build();
    }

    /**
     * Allows the configured frontend origins to call {@code /api/**} with a bearer token. No cookies are used, so
     * credentials are not allowed.
     */
    @Bean
    CorsConfigurationSource corsConfigurationSource(@Value("${app.cors.allowed-origins}") List<String> allowedOrigins) {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(allowedOrigins);
        configuration.setAllowedMethods(List.of("GET", "POST", "PATCH", "PUT", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(List.of(HttpHeaders.AUTHORIZATION, HttpHeaders.CONTENT_TYPE));
        configuration.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", configuration);
        return source;
    }

}
