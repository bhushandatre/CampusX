package com.campusx.events;

/** Kafka topic names in one place. The message key decides the partition, so we key by the entity id. */
public final class Topics {

    public static final String LISTING_CREATED = "listing.created";   // key: listingId, consumed by the matcher
    public static final String LISTING_CLAIMED = "listing.claimed";   // key: listingId
    public static final String CLAIM_UPDATED = "claim.updated";       // key: listingId
    public static final String EMAIL_REQUESTED = "email.requested";   // key: recipient address
    public static final String MESSAGE_SENT = "message.sent";         // key: conversationId
    public static final String IMAGE_UPLOADED = "image.uploaded";     // key: listingId, consumed by the image worker
    public static final String PRICE_DROPPED = "listing.price-dropped"; // key: listingId, fans out to watchers
    public static final String DLT_SUFFIX = ".DLT";

    private Topics() {
    }
}
