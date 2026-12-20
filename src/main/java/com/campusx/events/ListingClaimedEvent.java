package com.campusx.events;

import java.time.Instant;

public record ListingClaimedEvent(String eventId, Long listingId, Long ownerId, Long claimantId, String listingType,
                                  String title, Instant occurredAt) {
}
