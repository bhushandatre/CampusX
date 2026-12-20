package com.campusx.watchlist;

import com.campusx.common.ApiException;
import com.campusx.events.PriceDroppedEvent;
import com.campusx.listing.Listing;
import com.campusx.listing.ListingMapper;
import com.campusx.listing.ListingRepository;
import com.campusx.listing.dto.ListingResponse;
import com.campusx.media.ImageService;
import com.campusx.notification.NotificationService;
import com.campusx.notification.NotificationType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Wishlist ("saved items") and price-drop alerts. We remember the price when the item was saved; when the
 * seller lowers it, ListingService publishes listing.price-dropped and the consumer alerts every watcher for
 * whom the new price is lower than what they saw.
 */
@Service
public class WatchlistService {

    public record WatchedItem(ListingResponse listing, BigDecimal priceWhenSaved, boolean priceDropped, Instant savedAt) {
    }

    private record Row(long listingId, BigDecimal priceSeen, Instant savedAt) {
    }

    private final JdbcTemplate jdbc;
    private final ListingRepository listings;
    private final ListingMapper mapper;
    private final ImageService images;
    private final NotificationService notifications;

    public WatchlistService(JdbcTemplate jdbc, ListingRepository listings, ListingMapper mapper, ImageService images,
                            NotificationService notifications) {
        this.jdbc = jdbc;
        this.listings = listings;
        this.mapper = mapper;
        this.images = images;
        this.notifications = notifications;
    }

    @Transactional
    public void watch(Long userId, Long listingId) {
        Listing listing = listings.findById(listingId)
                .orElseThrow(() -> ApiException.notFound("LISTING_NOT_FOUND", "Listing " + listingId + " not found"));
        if (listing.isOwnedBy(userId)) {
            throw ApiException.badRequest("OWN_LISTING", "This is your own listing");
        }
        // INSERT IGNORE: saving twice is not an error, and the first price seen is kept.
        jdbc.update("INSERT IGNORE INTO watchlist (user_id, listing_id, price_seen) VALUES (?, ?, ?)",
                userId, listingId, listing.getPrice());
    }

    @Transactional
    public void unwatch(Long userId, Long listingId) {
        jdbc.update("DELETE FROM watchlist WHERE user_id = ? AND listing_id = ?", userId, listingId);
    }

    @Transactional(readOnly = true)
    public boolean isWatching(Long userId, Long listingId) {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM watchlist WHERE user_id = ? AND listing_id = ?",
                Integer.class, userId, listingId);
        return n != null && n > 0;
    }

    @Transactional(readOnly = true)
    public List<WatchedItem> list(Long userId) {
        List<Row> rows = jdbc.query("SELECT listing_id, price_seen, created_at FROM watchlist WHERE user_id = ? ORDER BY created_at DESC LIMIT 100",
                (rs, i) -> new Row(rs.getLong(1), rs.getBigDecimal(2), rs.getTimestamp(3).toInstant()), userId);
        List<Long> ids = rows.stream().map(Row::listingId).toList();
        Map<Long, Listing> byId = listings.findAllById(ids).stream()
                .filter(l -> !l.isHidden())
                .collect(Collectors.toMap(Listing::getId, Function.identity(), (a, b) -> a, LinkedHashMap::new));
        Map<Long, String> covers = images.coverUrls(byId.keySet());
        return rows.stream().filter(r -> byId.containsKey(r.listingId())).map(r -> {
            Listing l = byId.get(r.listingId());
            ListingResponse dto = mapper.toResponse(l);
            if (covers.containsKey(l.getId())) {
                dto = ListingResponse.copyWithImageUrls(dto, List.of(covers.get(l.getId())));
            }
            boolean dropped = r.priceSeen() != null && l.getPrice() != null && l.getPrice().compareTo(r.priceSeen()) < 0;
            return new WatchedItem(dto, r.priceSeen(), dropped, r.savedAt());
        }).toList();
    }

    /** Consumer side of listing.price-dropped. Idempotent through the notification key (event id + user). */
    public int onPriceDropped(PriceDroppedEvent e) {
        List<Long> watchers = jdbc.queryForList(
                "SELECT user_id FROM watchlist WHERE listing_id = ? AND (price_seen IS NULL OR price_seen > ?)",
                Long.class, e.listingId(), e.newPrice());
        for (Long userId : watchers) {
            notifications.notify(userId, NotificationType.PRICE_DROP, e.listingId(), e.eventId() + "-" + userId,
                    e.occurredAt(), "Price drop: " + e.title() + " is now Rs " + e.newPrice().stripTrailingZeros().toPlainString()
                            + " (was Rs " + e.oldPrice().stripTrailingZeros().toPlainString() + ")");
        }
        return watchers.size();
    }
}
