package com.campusx.events;

import java.time.Instant;

/** eventId is a UUID created once, so consumers can recognise a redelivered event. */
public record ListingCreatedEvent(String eventId, Long listingId, Long ownerId, String listingType, String title,
                                  Instant occurredAt) {
}
