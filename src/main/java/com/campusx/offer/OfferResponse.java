package com.campusx.offer;

import java.math.BigDecimal;
import java.time.Instant;

public record OfferResponse(Long id, Long listingId, String listingTitle, BigDecimal listingPrice, Long buyerId,
                            String buyerName, BigDecimal amount, BigDecimal counterAmount, String message,
                            OfferStatus status, Instant createdAt, Instant updatedAt) {

    static OfferResponse of(Offer o) {
        return new OfferResponse(o.getId(), o.getListing().getId(), o.getListing().getTitle(), o.getListing().getPrice(),
                o.getBuyer().getId(), o.getBuyer().getName(), o.getAmount(), o.getCounterAmount(), o.getMessage(),
                o.getStatus(), o.getCreatedAt(), o.getUpdatedAt());
    }
}
