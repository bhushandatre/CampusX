package com.campusx.rating;

import com.campusx.claim.ClaimRepository;
import com.campusx.claim.ClaimStatus;
import com.campusx.common.AfterCommit;
import com.campusx.common.ApiException;
import com.campusx.listing.Listing;
import com.campusx.listing.ListingCache;
import com.campusx.listing.ListingRepository;
import com.campusx.notification.NotificationService;
import com.campusx.notification.NotificationType;
import com.campusx.rating.RatingDtos.RatingItem;
import com.campusx.rating.RatingDtos.TrustProfile;
import com.campusx.user.User;
import com.campusx.user.UserRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Ratings and trust score. Only the person who actually got the item can rate, once per listing:
 * the buyer who reserved a sale item, or the owner whose claim on a found item was approved.
 * That rule (an APPROVED claim must exist) is what stops fake reviews from strangers.
 */
@Service
public class RatingService {

    private final RatingRepository ratings;
    private final ClaimRepository claims;
    private final ListingRepository listings;
    private final UserRepository users;
    private final NotificationService notifications;
    private final ListingCache cache;

    public RatingService(RatingRepository ratings, ClaimRepository claims, ListingRepository listings,
                         UserRepository users, NotificationService notifications, ListingCache cache) {
        this.ratings = ratings;
        this.claims = claims;
        this.listings = listings;
        this.users = users;
        this.notifications = notifications;
        this.cache = cache;
    }

    @Transactional
    public RatingItem rate(Long raterId, Long listingId, int stars, String comment) {
        Listing listing = listings.findWithDetailsById(listingId)
                .orElseThrow(() -> ApiException.notFound("LISTING_NOT_FOUND", "Listing " + listingId + " not found"));
        boolean gotIt = claims.findByListingIdAndClaimantId(listingId, raterId)
                .filter(c -> c.getStatus() == ClaimStatus.APPROVED).isPresent();
        if (!gotIt) {
            throw ApiException.forbidden("NOT_ALLOWED_TO_RATE",
                    "Only the person who got this item can rate its owner");
        }
        if (ratings.existsByListingIdAndRaterId(listingId, raterId)) {
            throw alreadyRated();
        }
        User owner = listing.getOwner();
        String text = comment == null || comment.isBlank() ? null : comment.trim();
        Rating saved;
        try {
            saved = ratings.saveAndFlush(new Rating(listing, users.getReferenceById(raterId), owner, stars, text));
        } catch (DataIntegrityViolationException ex) {
            throw alreadyRated();   // double tap
        }
        users.addRating(owner.getId(), stars);
        cache.evictAfterCommit(listingId);
        Long ownerId = owner.getId();
        String title = listing.getTitle();
        Long ratingId = saved.getId();
        // DynamoDB is not part of the MySQL transaction: write the alert only once the rating is committed.
        AfterCommit.run(() -> notifications.notify(ownerId, NotificationType.NEW_RATING, listingId, "rating-" + ratingId,
                saved.getCreatedAt(), "You got " + stars + (stars == 1 ? " star" : " stars") + " for " + title));
        return RatingItem.of(saved);
    }

    @Transactional(readOnly = true)
    public RatingItem mine(Long raterId, Long listingId) {
        return ratings.findByListingIdAndRaterId(listingId, raterId).map(RatingItem::of)
                .orElseThrow(() -> ApiException.notFound("RATING_NOT_FOUND", "You have not rated this listing"));
    }

    @Transactional(readOnly = true)
    public TrustProfile profile(Long userId) {
        User user = users.findById(userId)
                .orElseThrow(() -> ApiException.notFound("USER_NOT_FOUND", "User not found"));
        var recent = ratings.findByRateeIdOrderByCreatedAtDesc(userId, PageRequest.of(0, 10)).stream()
                .map(RatingItem::of).toList();
        return new TrustProfile(user.getId(), user.getName(), user.getRatingAverage(), user.getRatingCount(), recent);
    }

    private static ApiException alreadyRated() {
        return ApiException.conflict("ALREADY_RATED", "You already rated this listing");
    }
}
