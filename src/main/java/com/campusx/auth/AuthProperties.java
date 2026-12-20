package com.campusx.auth;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.List;

/**
 * Typed view of the campusx.auth.* settings in application.yml. Spring converts "15m" and "7d"
 * into Duration objects for us. Registered by @ConfigurationPropertiesScan in SecurityConfig.
 */
@ConfigurationProperties(prefix = "campusx.auth")
public record AuthProperties(
        String allowedEmailDomain,
        String jwtSecret,
        Duration accessTokenTtl,
        Duration refreshTokenTtl,
        boolean requireEmailVerification,
        List<String> adminEmails,
        Duration verifyTokenTtl,
        Duration resetTokenTtl) {

    public boolean isAdminEmail(String email) {
        return adminEmails != null && adminEmails.stream().anyMatch(a -> a.trim().equalsIgnoreCase(email));
    }
}
