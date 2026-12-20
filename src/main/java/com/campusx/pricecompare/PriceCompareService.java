package com.campusx.pricecompare;

import com.campusx.common.ApiException;
import com.campusx.common.RateLimiter;
import com.campusx.listing.Listing;
import com.campusx.listing.ListingRepository;
import com.campusx.listing.ListingType;
import com.campusx.pricecompare.PriceDtos.Offer;
import com.campusx.pricecompare.PriceDtos.PriceComparison;
import com.campusx.pricecompare.PriceDtos.StoreLink;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * "Is this campus deal good?" Compares a sale listing (or any search text) with new prices online.
 *
 * - Live prices come from a PriceProvider and are cached in Redis for 6 hours per query: prices do not
 *   change by the minute, and the paid API is called once per query instead of once per page view.
 * - Each user gets 20 lookups an hour, so one person cannot burn the monthly API quota.
 * - Store links (Amazon, Flipkart, Croma, Google Shopping, OLX) always work, even with no API key.
 */
@Service
public class PriceCompareService {

    private static final Duration CACHE_TTL = Duration.ofHours(6);
    private static final int MAX_OFFERS = 8;
    private static final int LOOKUPS_PER_HOUR = 20;

    private final PriceProvider provider;
    private final ListingRepository listings;
    private final StringRedisTemplate redis;
    private final JsonMapper jsonMapper;
    private final RateLimiter rateLimiter;
    private final Clock clock;

    public PriceCompareService(PriceProvider provider, ListingRepository listings, StringRedisTemplate redis,
                               JsonMapper jsonMapper, RateLimiter rateLimiter, Clock clock) {
        this.provider = provider;
        this.listings = listings;
        this.redis = redis;
        this.jsonMapper = jsonMapper;
        this.rateLimiter = rateLimiter;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public PriceComparison forListing(Long userId, Long listingId) {
        Listing listing = listings.findById(listingId)
                .orElseThrow(() -> ApiException.notFound("LISTING_NOT_FOUND", "Listing " + listingId + " not found"));
        if (listing.getType() != ListingType.SALE) {
            throw ApiException.badRequest("NOT_FOR_SALE", "Price comparison is for items on sale");
        }
        return compare(userId, listing.getTitle(), listing.getPrice());
    }

    public PriceComparison forQuery(Long userId, String query) {
        return compare(userId, query, null);
    }

    private PriceComparison compare(Long userId, String rawQuery, BigDecimal campusPrice) {
        String query = rawQuery.replaceAll("\\s+", " ").trim();
        if (query.length() < 2) {
            throw ApiException.badRequest("QUERY_TOO_SHORT", "Type what you want to compare");
        }
        List<Offer> offers = provider.isEnabled() ? cachedOffers(userId, query) : List.of();
        Offer cheapest = offers.stream().min(Comparator.comparing(Offer::price)).orElse(null);
        BigDecimal savings = cheapest != null && campusPrice != null ? cheapest.price().subtract(campusPrice) : null;
        return new PriceComparison(query, campusPrice, offers, cheapest, savings, storeLinks(query),
                provider.isEnabled(), clock.instant());
    }

    private List<Offer> cachedOffers(Long userId, String query) {
        String key = "prices:" + query.toLowerCase(Locale.ROOT);
        String cached = redis.opsForValue().get(key);
        if (cached != null) {
            return jsonMapper.readValue(cached, new TypeReference<List<Offer>>() { });
        }
        // Only cache misses cost API quota, so only they count against the user's limit.
        if (!rateLimiter.tryAcquire("rl:user:" + userId + ":prices", LOOKUPS_PER_HOUR, Duration.ofHours(1))) {
            throw ApiException.tooManyRequests("RATE_LIMITED", "Too many price checks, try again in a while");
        }
        List<Offer> offers = provider.search(query).stream()
                .sorted(Comparator.comparing(Offer::price))
                .limit(MAX_OFFERS)
                .toList();
        if (!offers.isEmpty()) {
            redis.opsForValue().set(key, jsonMapper.writeValueAsString(offers), CACHE_TTL);
        }
        return offers;
    }

    static List<StoreLink> storeLinks(String query) {
        String q = URLEncoder.encode(query, StandardCharsets.UTF_8);
        String slug = query.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("(^-|-$)", "");
        return List.of(
                new StoreLink("Amazon", "https://www.amazon.in/s?k=" + q),
                new StoreLink("Flipkart", "https://www.flipkart.com/search?q=" + q),
                new StoreLink("Croma", "https://www.croma.com/searchB?q=" + q),
                new StoreLink("Google Shopping", "https://www.google.com/search?tbm=shop&q=" + q),
                new StoreLink("OLX (used)", "https://www.olx.in/items/q-" + slug));
    }
}
