package com.campusx.common;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param requestsPerMinutePerIp  fixed window per client IP (anonymous floods)
 * @param listingsPerHourPerUser  new posts per user per hour (spam)
 * @param userBurst               token bucket size per signed-in user (requests that can arrive at once)
 * @param userRefillPerSecond     sustained requests per second per signed-in user
 */
@ConfigurationProperties(prefix = "campusx.rate-limit")
public record RateLimitProperties(int requestsPerMinutePerIp, int listingsPerHourPerUser, int userBurst,
                                  double userRefillPerSecond) {
}
