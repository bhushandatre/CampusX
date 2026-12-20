package com.campusx.claim;

import com.campusx.listing.ListingStatus;

import java.time.Instant;

/** answer is only returned to the listing owner and to the claimant who wrote it. */
public record ClaimResponse(Long claimId, Long listingId, Long claimantId, String claimantName, ClaimStatus status,
                            String answer, ListingStatus listingStatus, Instant createdAt, Instant decidedAt) {

    static ClaimResponse of(Claim c) {
        return new ClaimResponse(c.getId(), c.getListing().getId(), c.getClaimant().getId(), c.getClaimant().getName(),
                c.getStatus(), c.getAnswer(), c.getListing().getStatus(), c.getCreatedAt(), c.getDecidedAt());
    }
}
