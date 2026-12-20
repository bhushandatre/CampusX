package com.campusx.claim;

import com.campusx.listing.ListingStatus;

import java.time.Instant;

public record ClaimResponse(Long claimId, Long listingId, Long claimantId, ListingStatus listingStatus, Instant createdAt) {
}
