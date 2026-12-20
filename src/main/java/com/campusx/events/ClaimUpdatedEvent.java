package com.campusx.events;

import java.time.Instant;

/**
 * A claim request was made, approved or rejected. recipientId is who gets the alert:
 * the finder for REQUESTED, the claimant for APPROVED and REJECTED.
 */
public record ClaimUpdatedEvent(String eventId, Long listingId, Long recipientId, Change change, String title,
                                String actorName, Instant occurredAt) {

    public enum Change { REQUESTED, APPROVED, REJECTED }
}
