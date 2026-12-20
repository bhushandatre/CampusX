package com.campusx.config;

import com.campusx.auth.JwtAuthenticationFilter;
import com.campusx.auth.JwtService;
import com.campusx.common.ApiError;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import tools.jackson.databind.json.JsonMapper;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Clock;

/**
 * Stateless security: no HTTP session, no CSRF token (we do not use cookies), every request
 * carries its own JWT. Public: auth endpoints, health, Swagger. Everything else needs a token.
 */
@Configuration
@ConfigurationPropertiesScan("com.campusx")
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, JwtService jwtService, JsonMapper jsonMapper)
            throws Exception {
        http
                .csrf(csrf -> csrf.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/api/v1/auth/**").permitAll()
                        .requestMatchers("/actuator/health/**", "/actuator/info").permitAll()
                        // Scraped by Prometheus on the internal network; Nginx returns 404 for /actuator/* outside
                        .requestMatchers("/actuator/prometheus").permitAll()
                        .requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                        .requestMatchers("/error").permitAll()
                        .requestMatchers("/ws").permitAll()   // the JWT is checked in the WebSocket handshake
                        .requestMatchers("/api/v1/admin/**").hasRole("ADMIN")
                        .anyRequest().authenticated())
                .exceptionHandling(e -> e
                        // No or invalid token -> 401 in our standard error shape
                        .authenticationEntryPoint((req, res, ex) ->
                                writeError(res, jsonMapper, HttpStatus.UNAUTHORIZED, "UNAUTHORIZED",
                                        "Missing or invalid access token"))
                        // Valid token but not allowed -> 403
                        .accessDeniedHandler((req, res, ex) ->
                                writeError(res, jsonMapper, HttpStatus.FORBIDDEN, "FORBIDDEN", "Access denied")))
                .addFilterBefore(new JwtAuthenticationFilter(jwtService), UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();   // strength 10 by default: about 100 ms per hash
    }

    /** Injecting a Clock (instead of calling Instant.now()) lets tests control time, e.g. token expiry. */
    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }

    private static void writeError(HttpServletResponse res, JsonMapper mapper, HttpStatus status,
                                   String code, String message) throws IOException {
        res.setStatus(status.value());
        res.setContentType(MediaType.APPLICATION_JSON_VALUE);
        mapper.writeValue(res.getOutputStream(), ApiError.of(code, message));
    }
}
