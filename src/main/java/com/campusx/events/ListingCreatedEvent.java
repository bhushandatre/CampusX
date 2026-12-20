package com.campusx.events;

import java.time.Instant;

/** eventId is a UUID created once, so consumers can recognise a redelivered event. */
/** kind is LOST or FOUND for lost-and-found listings (null for SALE); the matcher uses it. */
public record ListingCreatedEvent(String eventId, Long listingId, Long ownerId, String listingType, String kind,
                                  String title, Instant occurredAt) {
}
