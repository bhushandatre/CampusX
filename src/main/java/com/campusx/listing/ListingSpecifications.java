package com.campusx.listing;

import com.campusx.listing.dto.ListingSearchCriteria;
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
 * Keyword search uses LIKE '%q%' so results are visible immediately and behave the same in tests.
 * The FULLTEXT index on (title, description) in V1 is ready for the faster upgrade,
 * MATCH(title, description) AGAINST (? IN BOOLEAN MODE), which needs a native query.
 */
public final class ListingSpecifications {

    private ListingSpecifications() {
    }

    public static Specification<Listing> from(ListingSearchCriteria c) {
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
        if (c.q() != null && !c.q().isBlank()) {
            String pattern = "%" + escapeLike(c.q().trim()) + "%";
            parts.add((root, query, cb) -> cb.or(
                    cb.like(root.get("title"), pattern, '\\'),
                    cb.like(root.get("description"), pattern, '\\')));
        }
        return Specification.allOf(parts);
    }

    /** Stops a user's "%" or "_" from acting as a wildcard. */
    static String escapeLike(String s) {
        return s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
