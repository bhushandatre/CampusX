package com.campusx.offer;

/**
 * PENDING   buyer offered, seller has not answered
 * COUNTERED seller proposed another price, buyer has not answered
 * ACCEPTED  a price was agreed; the item is reserved for this buyer
 * REJECTED  seller (or, for a counter, buyer) said no, or the item went to someone else
 * WITHDRAWN buyer took the offer back
 */
public enum OfferStatus {
    PENDING, COUNTERED, ACCEPTED, REJECTED, WITHDRAWN;

    public boolean isActive() {
        return this == PENDING || this == COUNTERED;
    }
}
