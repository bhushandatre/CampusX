package com.campusx.listing;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties(prefix = "campusx.cache")
public record ListingCacheProperties(Duration listingTtl, Duration recentFeedTtl) {
}
