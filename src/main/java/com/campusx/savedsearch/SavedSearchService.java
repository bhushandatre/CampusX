package com.campusx.savedsearch;

import com.campusx.common.ApiException;
import com.campusx.events.ListingCreatedEvent;
import com.campusx.listing.Listing;
import com.campusx.listing.ListingRepository;
import com.campusx.listing.ListingStatus;
import com.campusx.listing.ListingType;
import com.campusx.notification.NotificationService;
import com.campusx.notification.NotificationType;
import com.campusx.search.EditDistance;
import com.campusx.search.SearchVocabulary;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Saved searches: "tell me when someone sells a cycle under 3000". Checked against every new listing by a
 * Kafka consumer (group campusx-saved-search), so posting never waits for it.
 *
 * Matching is two steps: SQL narrows by the structured filters (type, category, price) using
 * idx_saved_searches_type_category, then Java checks the words, because the saved words must be found in the
 * new post, the reverse of a normal search. Every word must appear (as a prefix, or 1 typo away for long words).
 */
@Service
public class SavedSearchService {

    private static final Logger log = LoggerFactory.getLogger(SavedSearchService.class);
    static final int MAX_PER_USER = 10;

    public record SavedSearch(Long id, String q, ListingType type, Long categoryId, BigDecimal maxPrice,
                              Instant createdAt) {
    }

    private final JdbcTemplate jdbc;
    private final ListingRepository listings;
    private final NotificationService notifications;

    public SavedSearchService(JdbcTemplate jdbc, ListingRepository listings, NotificationService notifications) {
        this.jdbc = jdbc;
        this.listings = listings;
        this.notifications = notifications;
    }

    @Transactional
    public SavedSearch create(Long userId, String q, ListingType type, Long categoryId, BigDecimal maxPrice) {
        String words = q == null || q.isBlank() ? null : q.trim();
        if (words == null && categoryId == null && maxPrice == null) {
            throw ApiException.badRequest("EMPTY_SEARCH", "Add some words, a category or a price to save a search");
        }
        // Lock the user's row so two parallel saves cannot both pass the "fewer than 10" check.
        jdbc.queryForObject("SELECT id FROM users WHERE id = ? FOR UPDATE", Long.class, userId);
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM saved_searches WHERE user_id = ?", Integer.class, userId);
        if (count != null && count >= MAX_PER_USER) {
            throw ApiException.badRequest("TOO_MANY_SAVED_SEARCHES", "You can keep up to " + MAX_PER_USER + " saved searches");
        }
        var keys = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO saved_searches (user_id, q, type, category_id, max_price) VALUES (?, ?, ?, ?, ?)",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setLong(1, userId);
            ps.setString(2, words);
            ps.setString(3, type == null ? null : type.name());
            ps.setObject(4, categoryId);
            ps.setBigDecimal(5, maxPrice);
            return ps;
        }, keys);
        long id = keys.getKey().longValue();
        return list(userId).stream().filter(s -> s.id() == id).findFirst().orElseThrow();
    }

    @Transactional(readOnly = true)
    public List<SavedSearch> list(Long userId) {
        return jdbc.query("SELECT id, q, type, category_id, max_price, created_at FROM saved_searches WHERE user_id = ? ORDER BY id DESC",
                (rs, i) -> new SavedSearch(rs.getLong(1), rs.getString(2),
                        rs.getString(3) == null ? null : ListingType.valueOf(rs.getString(3)),
                        (Long) rs.getObject(4, Long.class), rs.getBigDecimal(5), rs.getTimestamp(6).toInstant()), userId);
    }

    @Transactional
    public void delete(Long userId, Long id) {
        if (jdbc.update("DELETE FROM saved_searches WHERE id = ? AND user_id = ?", id, userId) == 0) {
            throw ApiException.notFound("SAVED_SEARCH_NOT_FOUND", "Saved search not found");
        }
    }

    private record Candidate(long id, long userId, String q) {
    }

    /** Alerts each user at most once per new listing, even if several of their searches match it. */
    @Transactional(readOnly = true)
    public int onListingCreated(ListingCreatedEvent event) {
        Listing listing = listings.findWithDetailsById(event.listingId()).orElse(null);
        if (listing == null || listing.isHidden() || listing.getStatus() != ListingStatus.OPEN) {
            return 0;
        }
        List<Candidate> candidates = jdbc.query("""
                SELECT id, user_id, q FROM saved_searches
                WHERE user_id <> ?
                  AND (type IS NULL OR type = ?)
                  AND (category_id IS NULL OR category_id = ?)
                  AND (max_price IS NULL OR (? IS NOT NULL AND ? <= max_price))
                LIMIT 5000""",
                (rs, i) -> new Candidate(rs.getLong(1), rs.getLong(2), rs.getString(3)),
                listing.getOwner().getId(), listing.getType().name(), listing.getCategory().getId(),
                listing.getPrice(), listing.getPrice());
        Set<String> postWords = new HashSet<>(SearchVocabulary.words(listing.getTitle() + " " + listing.getDescription()));
        Set<Long> alerted = new HashSet<>();
        for (Candidate c : candidates) {
            if (alerted.contains(c.userId()) || !wordsMatch(c.q(), postWords)) {
                continue;
            }
            alerted.add(c.userId());
            notifications.notify(c.userId(), NotificationType.SAVED_SEARCH_HIT, listing.getId(),
                    event.eventId() + "-ss" + c.userId(), event.occurredAt(),
                    "New post for your saved search" + (c.q() == null ? "" : " \"" + c.q() + "\"") + ": " + listing.getTitle()
                            + (listing.getPrice() == null ? "" : " for Rs " + listing.getPrice().stripTrailingZeros().toPlainString()));
        }
        if (!alerted.isEmpty()) {
            log.info("Listing {} matched saved searches of {} users", listing.getId(), alerted.size());
        }
        return alerted.size();
    }

    static boolean wordsMatch(String q, Set<String> postWords) {
        if (q == null) {
            return true;
        }
        for (String w : SearchVocabulary.words(q)) {
            boolean found = postWords.stream().anyMatch(p -> p.startsWith(w)
                    || (w.length() >= 5 && Math.abs(p.length() - w.length()) <= 1 && EditDistance.levenshtein(w, p, 1) <= 1));
            if (!found) {
                return false;
            }
        }
        return true;
    }
}
