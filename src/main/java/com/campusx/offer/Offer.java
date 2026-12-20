package com.campusx.offer;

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
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * A price negotiation between one buyer and the seller of a sale listing. The state machine lives here,
 * so a controller cannot, say, counter an accepted offer. @Version stops two taps (accept and reject at once)
 * from both winning.
 */
@Entity
@Table(name = "offers")
public class Offer {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "listing_id")
    private Listing listing;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "buyer_id")
    private User buyer;

    @Column(nullable = false)
    private BigDecimal amount;

    @Column(name = "counter_amount")
    private BigDecimal counterAmount;

    private String message;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private OfferStatus status;

    @Version
    private int version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** Generated column (V8) used only by the "one live offer per buyer" UNIQUE key. */
    @Column(name = "active_listing_id", insertable = false, updatable = false)
    private Long activeListingId;

    protected Offer() {
    }

    public Offer(Listing listing, User buyer, BigDecimal amount, String message) {
        this.listing = listing;
        this.buyer = buyer;
        this.amount = amount;
        this.message = message;
        this.status = OfferStatus.PENDING;
        this.createdAt = Instant.now();
        this.updatedAt = createdAt;
    }

    @PreUpdate
    void touch() {
        this.updatedAt = Instant.now();
    }

    /** Seller proposes another price. */
    public void counter(BigDecimal price) {
        require(OfferStatus.PENDING, "Only a new offer can be countered");
        this.counterAmount = price;
        this.status = OfferStatus.COUNTERED;
    }

    /** The agreed price: the buyer's amount, or the seller's counter if the buyer accepted that. */
    public BigDecimal accept() {
        if (!status.isActive()) {
            throw notActive();
        }
        BigDecimal agreed = status == OfferStatus.COUNTERED ? counterAmount : amount;
        this.status = OfferStatus.ACCEPTED;
        return agreed;
    }

    public void reject() {
        if (!status.isActive()) {
            throw notActive();
        }
        this.status = OfferStatus.REJECTED;
    }

    public void withdraw() {
        if (!status.isActive()) {
            throw notActive();
        }
        this.status = OfferStatus.WITHDRAWN;
    }

    private void require(OfferStatus expected, String message) {
        if (status != expected) {
            throw ApiException.conflict("INVALID_OFFER_STATE", message + " (offer is " + status + ")");
        }
    }

    private ApiException notActive() {
        return ApiException.conflict("INVALID_OFFER_STATE", "This offer is already " + status);
    }

    public Long getId() {
        return id;
    }

    public Listing getListing() {
        return listing;
    }

    public User getBuyer() {
        return buyer;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public BigDecimal getCounterAmount() {
        return counterAmount;
    }

    public String getMessage() {
        return message;
    }

    public OfferStatus getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
