package com.campusx.listing.dto;

import com.campusx.listing.ListingStatus;
import com.campusx.listing.ListingType;
import com.campusx.listing.LostFoundKind;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record ListingResponse(
        Long id,
        ListingType type,
        LostFoundKind kind,
        String title,
        String description,
        Long categoryId,
        String categoryName,
        BigDecimal price,
        ListingStatus status,
        String locationText,
        String verificationQuestion,
        Long ownerId,
        String ownerName,
        int version,
        Instant createdAt,
        Instant updatedAt,
        boolean hidden,
        Instant matchEmailAt,
        Double ownerRating,
        int ownerRatingCount,
        List<String> imageUrls) {

    /**
     * Copy with image URLs filled in (records are immutable). Static on purpose: MapStruct would
     * treat an instance method like withImageUrls(..) returning ListingResponse as a fluent setter.
     */
    public static ListingResponse copyWithImageUrls(ListingResponse r, List<String> urls) {
        return new ListingResponse(r.id, r.type, r.kind, r.title, r.description, r.categoryId, r.categoryName, r.price,
                r.status, r.locationText, r.verificationQuestion, r.ownerId, r.ownerName, r.version, r.createdAt, r.updatedAt, r.hidden, r.matchEmailAt, r.ownerRating, r.ownerRatingCount, urls);
    }
}
