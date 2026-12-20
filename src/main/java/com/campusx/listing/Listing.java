package com.campusx.listing;

import com.campusx.common.ApiException;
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
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * A lost/found or for-sale post. State changes go through methods (close, markTaken) that enforce
 * the status machine, instead of public setters that would let any code set any status.
 */
@Entity
@Table(name = "listings")
public class Listing {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id")
    private User owner;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ListingType type;

    /** LOST or FOUND for LOST_FOUND listings, null for SALE. */
    @Enumerated(EnumType.STRING)
    private LostFoundKind kind;

    @Column(nullable = false)
    private String title;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String description;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "category_id")
    private Category category;

    private BigDecimal price;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ListingStatus status;

    @Column(name = "location_text")
    private String locationText;

    /** FOUND posts only: a question only the real owner can answer. Shown publicly; the answer is never stored. */
    @Column(name = "verification_question", length = 200)
    private String verificationQuestion;

    /** Hidden by moderation (3 reports, or a moderator removed it). Excluded from search and matching. */
    @Column(nullable = false)
    private boolean hidden;

    /** When to email the owner a match update (null = no reminder). Set by the owner, cleared once sent. */
    @Column(name = "match_email_at")
    private Instant matchEmailAt;

    /**
     * Optimistic locking. Hibernate adds "AND version = ?" to every UPDATE and increments it.
     * If another transaction already bumped it, the UPDATE matches 0 rows and Hibernate throws
     * an OptimisticLockException (Spring: ObjectOptimisticLockingFailureException) -> HTTP 409.
     */
    @Version
    private int version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Listing() {
    }

    public Listing(User owner, ListingType type, LostFoundKind kind, String title, String description,
                   Category category, BigDecimal price, String locationText) {
        this.owner = owner;
        this.type = type;
        this.kind = type == ListingType.LOST_FOUND ? kind : null;
        this.title = title;
        this.description = description;
        this.category = category;
        this.price = price;
        this.locationText = locationText;
        this.status = ListingStatus.OPEN;
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
    }

    @PreUpdate
    void touch() {
        this.updatedAt = Instant.now();
    }

    public boolean isOwnedBy(Long userId) {
        return owner.getId().equals(userId);
    }

    public void updateDetails(String title, String description, Category category, BigDecimal price,
                              String locationText) {
        if (status == ListingStatus.CLOSED) {
            throw ApiException.conflict("LISTING_CLOSED", "A closed listing cannot be edited");
        }
        if (title != null) this.title = title;
        if (description != null) this.description = description;
        if (category != null) this.category = category;
        if (price != null) this.price = price;
        if (locationText != null) this.locationText = locationText;
    }

    /** Kept only for FOUND posts; blank clears it. */
    public void setVerificationQuestion(String question) {
        if (status == ListingStatus.CLOSED) {
            throw ApiException.conflict("LISTING_CLOSED", "A closed listing cannot be edited");
        }
        this.verificationQuestion = kind == LostFoundKind.FOUND && question != null && !question.isBlank()
                ? question.trim() : null;
    }

    public String getVerificationQuestion() {
        return verificationQuestion;
    }

    public void setMatchEmailAt(Instant at) {
        this.matchEmailAt = at;
    }

    public Instant getMatchEmailAt() {
        return matchEmailAt;
    }

    public void hide() {
        this.hidden = true;
    }

    public void unhide() {
        this.hidden = false;
    }

    public boolean isHidden() {
        return hidden;
    }

    /** Moderator removal: close whatever the state, and hide. */
    public void remove() {
        if (status != ListingStatus.CLOSED) {
            this.status = ListingStatus.CLOSED;
        }
        this.hidden = true;
    }

    public void close() {
        moveTo(ListingStatus.CLOSED);
    }

    /** A claim on a found item makes it CLAIMED; a reservation of a sale item makes it RESERVED. */
    public void markTaken() {
        moveTo(type == ListingType.SALE ? ListingStatus.RESERVED : ListingStatus.CLAIMED);
    }

    private void moveTo(ListingStatus next) {
        if (!status.canMoveTo(next)) {
            throw ApiException.conflict("INVALID_STATUS_TRANSITION",
                    "Listing cannot move from " + status + " to " + next);
        }
        this.status = next;
    }

    public Long getId() {
        return id;
    }

    public User getOwner() {
        return owner;
    }

    public ListingType getType() {
        return type;
    }

    public LostFoundKind getKind() {
        return kind;
    }

    public String getTitle() {
        return title;
    }

    public String getDescription() {
        return description;
    }

    public Category getCategory() {
        return category;
    }

    public BigDecimal getPrice() {
        return price;
    }

    public ListingStatus getStatus() {
        return status;
    }

    public String getLocationText() {
        return locationText;
    }

    public int getVersion() {
        return version;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
