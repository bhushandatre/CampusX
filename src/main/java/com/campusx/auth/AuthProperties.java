package com.campusx.auth;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Typed view of the campusx.auth.* settings in application.yml. Spring converts "15m" and "7d"
 * into Duration objects for us. Registered by @ConfigurationPropertiesScan in SecurityConfig.
 */
@ConfigurationProperties(prefix = "campusx.auth")
public record AuthProperties(
        String allowedEmailDomain,
        String jwtSecret,
        Duration accessTokenTtl,
        Duration refreshTokenTtl) {
}
