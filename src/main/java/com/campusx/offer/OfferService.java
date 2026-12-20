package com.campusx.offer;

import com.campusx.claim.ClaimService;
import com.campusx.common.AfterCommit;
import com.campusx.common.ApiException;
import com.campusx.listing.Listing;
import com.campusx.listing.ListingRepository;
import com.campusx.listing.ListingStatus;
import com.campusx.listing.ListingType;
import com.campusx.notification.NotificationService;
import com.campusx.notification.NotificationType;
import com.campusx.user.User;
import com.campusx.user.UserRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Make an offer: buyer offers a price, seller accepts, rejects or counters, buyer accepts or rejects a counter.
 * Accepting reserves the item for that buyer through ClaimService (same optimistic-lock race protection as the
 * Reserve button) and closes every other live offer on the listing.
 */
@Service
public class OfferService {

    private final OfferRepository offers;
    private final ListingRepository listings;
    private final UserRepository users;
    private final ClaimService claims;
    private final NotificationService notifications;

    public OfferService(OfferRepository offers, ListingRepository listings, UserRepository users, ClaimService claims,
                        NotificationService notifications) {
        this.offers = offers;
        this.listings = listings;
        this.users = users;
        this.claims = claims;
        this.notifications = notifications;
    }

    @Transactional
    public OfferResponse make(Long buyerId, Long listingId, BigDecimal amount, String message) {
        Listing listing = listings.findWithDetailsById(listingId)
                .orElseThrow(() -> ApiException.notFound("LISTING_NOT_FOUND", "Listing " + listingId + " not found"));
        if (listing.getType() != ListingType.SALE) {
            throw ApiException.badRequest("NOT_FOR_SALE", "Offers are only for items on sale");
        }
        if (listing.isOwnedBy(buyerId)) {
            throw ApiException.badRequest("OWN_LISTING", "You cannot make an offer on your own listing");
        }
        if (listing.getStatus() != ListingStatus.OPEN || listing.isHidden()) {
            throw notAvailable();
        }
        if (amount.compareTo(listing.getPrice()) >= 0) {
            throw ApiException.badRequest("OFFER_NOT_LOWER", "Offer less than the asking price, or just reserve it");
        }
        Offer offer;
        try {
            offer = offers.saveAndFlush(new Offer(listing, users.getReferenceById(buyerId), amount,
                    message == null || message.isBlank() ? null : message.trim()));
        } catch (DataIntegrityViolationException ex) {
            // uk_offers_active: this buyer already has a live offer on this listing
            throw ApiException.conflict("OFFER_EXISTS", "You already have an open offer on this listing");
        }
        User buyer = users.findById(buyerId).orElseThrow();
        alert(listing.getOwner().getId(), NotificationType.OFFER_RECEIVED, listing, offer, "received",
                buyer.getName() + " offered Rs " + plain(amount) + " for " + listing.getTitle());
        return OfferResponse.of(offer);
    }

    /** Seller: counter a new offer with another price. */
    @Transactional
    public OfferResponse counter(Long sellerId, Long offerId, BigDecimal price) {
        Offer offer = sellersOffer(sellerId, offerId);
        if (price.compareTo(offer.getAmount()) <= 0) {
            throw ApiException.badRequest("COUNTER_TOO_LOW", "A counter offer must be above the buyer's offer");
        }
        if (price.compareTo(offer.getListing().getPrice()) > 0) {
            throw ApiException.badRequest("COUNTER_TOO_HIGH", "A counter offer cannot be above the asking price");
        }
        offer.counter(price);
        Offer saved = flush(offer);
        alert(offer.getBuyer().getId(), NotificationType.OFFER_COUNTERED, offer.getListing(), offer, "countered",
                "The seller countered with Rs " + plain(price) + " for " + offer.getListing().getTitle());
        return OfferResponse.of(saved);
    }

    /** Seller accepts a new offer, or buyer accepts the seller's counter. */
    @Transactional
    public OfferResponse accept(Long userId, Long offerId) {
        Offer offer = findOffer(offerId);
        Listing listing = offer.getListing();
        boolean seller = listing.isOwnedBy(userId);
        boolean buyer = offer.getBuyer().getId().equals(userId);
        if (!(seller && offer.getStatus() == OfferStatus.PENDING) && !(buyer && offer.getStatus() == OfferStatus.COUNTERED)) {
            throw ApiException.forbidden("NOT_YOUR_TURN",
                    "The seller accepts new offers; the buyer accepts counter offers");
        }
        BigDecimal agreed = offer.accept();
        claims.reserveFor(listing, offer.getBuyer());   // throws ALREADY_TAKEN if someone reserved it first
        List<Offer> others = offers.findByListingIdAndStatusInAndIdNot(listing.getId(),
                List.of(OfferStatus.PENDING, OfferStatus.COUNTERED), offer.getId());
        others.forEach(Offer::reject);
        Offer saved = flush(offer);
        Long notifyId = seller ? offer.getBuyer().getId() : listing.getOwner().getId();
        alert(notifyId, NotificationType.OFFER_ACCEPTED, listing, offer, "accepted",
                "Deal at Rs " + plain(agreed) + " for " + listing.getTitle() + ". Message each other to meet up.");
        others.forEach(o -> alert(o.getBuyer().getId(), NotificationType.OFFER_REJECTED, listing, o, "closed",
                listing.getTitle() + " was sold to another buyer"));
        return OfferResponse.of(saved);
    }

    /** Seller rejects a new offer, or buyer rejects the seller's counter. */
    @Transactional
    public OfferResponse reject(Long userId, Long offerId) {
        Offer offer = findOffer(offerId);
        Listing listing = offer.getListing();
        boolean seller = listing.isOwnedBy(userId);
        boolean buyer = offer.getBuyer().getId().equals(userId);
        if (!(seller && offer.getStatus() == OfferStatus.PENDING) && !(buyer && offer.getStatus() == OfferStatus.COUNTERED)) {
            throw ApiException.forbidden("NOT_YOUR_TURN", "Only the side that has to answer can reject");
        }
        offer.reject();
        Offer saved = flush(offer);
        alert(seller ? offer.getBuyer().getId() : listing.getOwner().getId(), NotificationType.OFFER_REJECTED, listing,
                offer, "rejected", (seller ? "Your offer was declined: " : "The buyer declined your counter: ")
                        + listing.getTitle());
        return OfferResponse.of(saved);
    }

    @Transactional
    public OfferResponse withdraw(Long buyerId, Long offerId) {
        Offer offer = findOffer(offerId);
        if (!offer.getBuyer().getId().equals(buyerId)) {
            throw ApiException.forbidden("NOT_YOUR_OFFER", "Only the buyer can withdraw an offer");
        }
        offer.withdraw();
        return OfferResponse.of(flush(offer));
    }

    /** Seller sees every offer on the listing; anyone else sees only their own. */
    @Transactional(readOnly = true)
    public List<OfferResponse> forListing(Long userId, Long listingId) {
        Listing listing = listings.findWithDetailsById(listingId)
                .orElseThrow(() -> ApiException.notFound("LISTING_NOT_FOUND", "Listing " + listingId + " not found"));
        var list = listing.isOwnedBy(userId)
                ? offers.findByListingIdOrderByCreatedAtDesc(listingId)
                : offers.findByListingIdAndBuyerIdOrderByCreatedAtDesc(listingId, userId);
        return list.stream().map(OfferResponse::of).toList();
    }

    @Transactional(readOnly = true)
    public List<OfferResponse> mine(Long buyerId) {
        return offers.findTop50ByBuyerIdOrderByCreatedAtDesc(buyerId).stream().map(OfferResponse::of).toList();
    }

    private Offer sellersOffer(Long sellerId, Long offerId) {
        Offer offer = findOffer(offerId);
        if (!offer.getListing().isOwnedBy(sellerId)) {
            throw ApiException.forbidden("NOT_LISTING_OWNER", "Only the seller can do this");
        }
        return offer;
    }

    private Offer findOffer(Long offerId) {
        return offers.findWithDetailsById(offerId)
                .orElseThrow(() -> ApiException.notFound("OFFER_NOT_FOUND", "Offer not found"));
    }

    private Offer flush(Offer offer) {
        try {
            return offers.saveAndFlush(offer);
        } catch (ObjectOptimisticLockingFailureException ex) {
            throw ApiException.conflict("OFFER_CHANGED", "This offer was just changed; reload and try again");
        }
    }

    private void alert(Long userId, NotificationType type, Listing listing, Offer offer, String step, String text) {
        Long listingId = listing.getId();
        String key = "offer-" + offer.getId() + "-" + step;
        Instant at = Instant.now();
        AfterCommit.run(() -> notifications.notify(userId, type, listingId, key, at, text));
    }

    private static String plain(BigDecimal amount) {
        return amount.stripTrailingZeros().toPlainString();
    }

    private static ApiException notAvailable() {
        return ApiException.conflict("LISTING_NOT_AVAILABLE", "This item is no longer available");
    }
}
