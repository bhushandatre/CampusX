package com.campusx.listing.dto;

import com.campusx.listing.ListingStatus;
import com.campusx.listing.ListingType;
import com.campusx.listing.LostFoundKind;

import java.math.BigDecimal;

/** All optional; null means "do not filter on this". */
public record ListingSearchCriteria(
        ListingType type,
        LostFoundKind kind,
        Long categoryId,
        BigDecimal minPrice,
        BigDecimal maxPrice,
        ListingStatus status,
        String q,
        Long ownerId) {

    public boolean isEmpty() {
        return type == null && kind == null && categoryId == null && minPrice == null && maxPrice == null
                && status == null && (q == null || q.isBlank()) && ownerId == null;
    }
}
