package com.campusx.claim;

import com.campusx.common.ApiException;
import com.campusx.listing.Listing;
import com.campusx.user.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * A request to claim a found item, or a reservation of a sale item.
 * Schema rules: one row per (listing, claimant), and at most one APPROVED row per listing.
 */
@Entity
@Table(name = "claims")
public class Claim {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "listing_id")
    private Listing listing;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "claimant_id")
    private User claimant;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ClaimStatus status;

    /** The claimant's answer to the finder's verification question, or a short note. */
    @Column(length = 500)
    private String answer;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "decided_at")
    private Instant decidedAt;

    protected Claim() {
    }

    private Claim(Listing listing, User claimant, ClaimStatus status, String answer) {
        this.listing = listing;
        this.claimant = claimant;
        this.status = status;
        this.answer = answer;
        this.createdAt = Instant.now();
        this.decidedAt = status == ClaimStatus.APPROVED ? createdAt : null;
    }

    /** Sale items: first come, first served, approved at once. */
    public static Claim reservation(Listing listing, User buyer) {
        return new Claim(listing, buyer, ClaimStatus.APPROVED, null);
    }

    /** Found items: waits for the finder to approve or reject. */
    public static Claim request(Listing listing, User claimant, String answer) {
        return new Claim(listing, claimant, ClaimStatus.PENDING, answer);
    }

    public void approve() {
        decide(ClaimStatus.APPROVED);
    }

    public void reject() {
        decide(ClaimStatus.REJECTED);
    }

    private void decide(ClaimStatus next) {
        if (status != ClaimStatus.PENDING) {
            throw ApiException.conflict("CLAIM_NOT_PENDING", "This request was already " +
                    status.name().toLowerCase());
        }
        this.status = next;
        this.decidedAt = Instant.now();
    }

    /** The claimant takes back a request the finder has not decided yet. */
    public void cancel() {
        if (status != ClaimStatus.PENDING) {
            throw ApiException.conflict("CLAIM_NOT_PENDING", "Only a pending request can be withdrawn");
        }
        this.status = ClaimStatus.CANCELLED;
        this.decidedAt = Instant.now();
    }

    /** Asking again after withdrawing reuses the row (one row per listing and claimant). */
    public void reopen(String newAnswer) {
        this.status = ClaimStatus.PENDING;
        this.answer = newAnswer;
        this.decidedAt = null;
    }

    public boolean isPending() {
        return status == ClaimStatus.PENDING;
    }

    public String getAnswer() {
        return answer;
    }

    public Instant getDecidedAt() {
        return decidedAt;
    }

    public Long getId() {
        return id;
    }

    public Listing getListing() {
        return listing;
    }

    public User getClaimant() {
        return claimant;
    }

    public ClaimStatus getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
