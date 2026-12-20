package com.campusx.pricecompare;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public final class PriceDtos {

    private PriceDtos() {
    }

    /** One online offer: shop, product title, price in INR and the link to buy it. */
    public record Offer(String store, String title, BigDecimal price, String url, String thumbnail) {
    }

    /** A "search this on X" link, always available even without a price API key. */
    public record StoreLink(String store, String url) {
    }

    /**
     * campusPrice/savings are set when comparing a sale listing: savings > 0 means the campus deal is cheaper
     * than the cheapest new offer online.
     */
    public record PriceComparison(String query, BigDecimal campusPrice, List<Offer> offers, Offer cheapestOnline,
                                  BigDecimal savings, List<StoreLink> storeLinks, boolean livePrices,
                                  Instant fetchedAt) {
    }
}
