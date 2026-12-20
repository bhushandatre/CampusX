package com.campusx.matching;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/** A stored (LOST listing, FOUND listing) pair with its score. UNIQUE on the pair in V2. */
@Entity
@Table(name = "listing_matches")
public class ListingMatch {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "lost_listing_id", nullable = false)
    private Long lostListingId;

    @Column(name = "found_listing_id", nullable = false)
    private Long foundListingId;

    @Column(nullable = false)
    private int score;

    @Column(nullable = false)
    private String reasons;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected ListingMatch() {
    }

    public ListingMatch(Long lostListingId, Long foundListingId, int score, String reasons) {
        this.lostListingId = lostListingId;
        this.foundListingId = foundListingId;
        this.score = score;
        this.reasons = reasons.length() > 255 ? reasons.substring(0, 255) : reasons;
        this.createdAt = Instant.now();
    }

    /** A later signal (a photo) raised the score of an already stored pair. */
    public boolean raiseTo(int newScore, String newReasons) {
        if (newScore <= score) {
            return false;
        }
        this.score = newScore;
        this.reasons = newReasons.length() > 255 ? newReasons.substring(0, 255) : newReasons;
        return true;
    }

    public Long getLostListingId() {
        return lostListingId;
    }

    public Long getFoundListingId() {
        return foundListingId;
    }

    public int getScore() {
        return score;
    }

    public String getReasons() {
        return reasons;
    }

    public Long otherThan(Long listingId) {
        return lostListingId.equals(listingId) ? foundListingId : lostListingId;
    }
}
