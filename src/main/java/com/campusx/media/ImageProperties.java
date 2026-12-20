package com.campusx.media;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties(prefix = "campusx.images")
public record ImageProperties(int maxPerListing, long maxBytes, Duration uploadUrlTtl, Duration viewUrlTtl) {
}
