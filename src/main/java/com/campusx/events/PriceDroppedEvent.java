package com.campusx.events;

import java.math.BigDecimal;
import java.time.Instant;

/** A seller lowered the price of a sale listing; everyone who saved it gets an alert. */
public record PriceDroppedEvent(String eventId, Long listingId, String title, BigDecimal oldPrice, BigDecimal newPrice,
                                Instant occurredAt) {
}
