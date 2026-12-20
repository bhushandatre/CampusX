package com.campusx.common;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "campusx.rate-limit")
public record RateLimitProperties(int requestsPerMinutePerIp, int listingsPerHourPerUser) {
}
