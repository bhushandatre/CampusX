package com.campusx.listing;

import com.campusx.listing.dto.ListingSearchCriteria;
import com.campusx.search.SearchFunctions;
import com.campusx.search.SearchQuery;
import org.springframework.data.jpa.domain.Specification;

import java.util.ArrayList;
import java.util.List;

/**
 * Turns optional search filters into one SQL WHERE clause. Only filters the caller sent are added,
 * so "type=SALE&maxPrice=500" becomes: WHERE type = 'SALE' AND price <= 500.
 *
 * Index: the composite index (status, type, created_at) serves the common feed query
 * "WHERE status = ? AND type = ? ORDER BY created_at DESC" without a filesort.
 *
 * Keyword search uses the FULLTEXT index from V1: MATCH(title, description) AGAINST (? IN BOOLEAN MODE),
 * through the match_against function registered in SearchFunctions. The index finds words, not substrings,
 * so it does not scan every row like LIKE '%q%' does. Words the index cannot hold (under 3 letters, Hindi
 * text) fall back to LIKE. Typo fixes are already folded into the SearchQuery by SearchVocabulary.
 */
public final class ListingSpecifications {

    private ListingSpecifications() {
    }

    /** Plain LIKE keyword search (no full-text); used where no SearchQuery was prepared. */
    public static Specification<Listing> from(ListingSearchCriteria c) {
        return from(c, null);
    }

    public static Specification<Listing> from(ListingSearchCriteria c, SearchQuery search) {
        List<Specification<Listing>> parts = new ArrayList<>();
        parts.add((root, query, cb) -> cb.isFalse(root.get("hidden")));   // moderated posts never show up
        if (c.type() != null) {
            parts.add((root, query, cb) -> cb.equal(root.get("type"), c.type()));
        }
        if (c.kind() != null) {
            parts.add((root, query, cb) -> cb.equal(root.get("kind"), c.kind()));
        }
        if (c.status() != null) {
            parts.add((root, query, cb) -> cb.equal(root.get("status"), c.status()));
        }
        if (c.categoryId() != null) {
            parts.add((root, query, cb) -> cb.equal(root.get("category").get("id"), c.categoryId()));
        }
        if (c.minPrice() != null) {
            parts.add((root, query, cb) -> cb.greaterThanOrEqualTo(root.get("price"), c.minPrice()));
        }
        if (c.maxPrice() != null) {
            parts.add((root, query, cb) -> cb.lessThanOrEqualTo(root.get("price"), c.maxPrice()));
        }
        if (c.ownerId() != null) {
            parts.add((root, query, cb) -> cb.equal(root.get("owner").get("id"), c.ownerId()));
        }
        if (search != null && !search.isEmpty()) {
            if (search.booleanQuery() != null) {
                String booleanQuery = search.booleanQuery();
                parts.add((root, query, cb) -> cb.greaterThan(
                        cb.function(SearchFunctions.MATCH_AGAINST, Double.class,
                                root.get("title"), root.get("description"), cb.literal(booleanQuery)), 0.0));
            }
            for (String term : search.likeTerms()) {
                parts.add(likeAnywhere(term));
            }
        } else if (c.q() != null && !c.q().isBlank()) {
            parts.add(likeAnywhere(c.q().trim()));
        }
        return Specification.allOf(parts);
    }

    private static Specification<Listing> likeAnywhere(String text) {
        String pattern = "%" + escapeLike(text) + "%";
        return (root, query, cb) -> cb.or(
                cb.like(root.get("title"), pattern, '\\'),
                cb.like(root.get("description"), pattern, '\\'));
    }

    /** Stops a user's "%" or "_" from acting as a wildcard. */
    static String escapeLike(String s) {
        return s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
