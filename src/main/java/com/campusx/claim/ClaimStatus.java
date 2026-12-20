package com.campusx.claim;

/**
 * PENDING: someone asked to claim a found item and the finder has not decided yet.
 * APPROVED: the finder accepted (or a sale item was reserved, which needs no approval).
 * REJECTED: the finder said no, or approved someone else.
 */
public enum ClaimStatus {
    PENDING,
    APPROVED,
    REJECTED,
    CANCELLED
}
