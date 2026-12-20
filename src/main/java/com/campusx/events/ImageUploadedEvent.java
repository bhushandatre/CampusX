package com.campusx.events;

import java.time.Instant;

/** A photo landed in S3 and waits for the image worker (thumbnail, content check, perceptual hash). */
public record ImageUploadedEvent(String eventId, Long listingId, Long imageId, String s3Key, Instant occurredAt) {
}
