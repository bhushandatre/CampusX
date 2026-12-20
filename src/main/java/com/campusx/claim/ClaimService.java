package com.campusx.claim;

import com.campusx.common.ApiException;
import com.campusx.events.ListingClaimedEvent;
import com.campusx.listing.Listing;
import com.campusx.listing.ListingCache;
import com.campusx.listing.ListingRepository;
import com.campusx.listing.ListingStatus;
import com.campusx.user.UserRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Claim a found item or reserve a sale item. Two users racing for the same listing:
 *
 * 1. Both read the listing at version N with status OPEN.
 * 2. Both change status and flush: UPDATE listings SET status=?, version=N+1 WHERE id=? AND version=N.
 * 3. MySQL row-locks the row for the first UPDATE; the second waits, then matches 0 rows because
 *    version is now N+1. Hibernate throws an optimistic lock failure -> we return 409.
 * 4. Backstop: claims.listing_id is UNIQUE, so even a bug above cannot create two claims.
 *
 * Why optimistic and not pessimistic (SELECT ... FOR UPDATE)? Conflicts are rare and requests are
 * short, so we avoid holding row locks while we work; the loser fails fast instead of queueing.
 * Pessimistic locking is the better choice when conflicts are frequent and retrying is expensive.
 */
@Service
public class ClaimService {

    private final ListingRepository listingRepository;
    private final ClaimRepository claimRepository;
    private final UserRepository userRepository;
    private final ListingCache cache;
    private final ApplicationEventPublisher events;

    public ClaimService(ListingRepository listingRepository, ClaimRepository claimRepository,
                        UserRepository userRepository, ListingCache cache, ApplicationEventPublisher events) {
        this.listingRepository = listingRepository;
        this.claimRepository = claimRepository;
        this.userRepository = userRepository;
        this.cache = cache;
        this.events = events;
    }

    @Transactional
    public ClaimResponse claim(Long userId, Long listingId) {
        Listing listing = listingRepository.findWithDetailsById(listingId)
                .orElseThrow(() -> ApiException.notFound("LISTING_NOT_FOUND", "Listing " + listingId + " not found"));
        if (listing.isOwnedBy(userId)) {
            throw ApiException.badRequest("OWN_LISTING", "You cannot claim or reserve your own listing");
        }
        if (listing.getStatus() != ListingStatus.OPEN) {
            throw alreadyTaken();
        }
        listing.markTaken();
        try {
            listingRepository.saveAndFlush(listing);   // version check happens here
            Claim claim = claimRepository.saveAndFlush(new Claim(listing, userRepository.getReferenceById(userId)));
            cache.evictAfterCommit(listingId);
            // Sent to Kafka only if this transaction commits (EventPublisher, AFTER_COMMIT).
            events.publishEvent(new ListingClaimedEvent(UUID.randomUUID().toString(), listingId,
                    listing.getOwner().getId(), userId, listing.getType().name(), listing.getTitle(),
                    claim.getCreatedAt()));
            return new ClaimResponse(claim.getId(), listing.getId(), userId, null, listing.getStatus(), claim.getCreatedAt());
        } catch (ObjectOptimisticLockingFailureException | DataIntegrityViolationException ex) {
            // Another request won the race between our read and our write.
            throw alreadyTaken();
        }
    }

    /** Who claimed/reserved a listing. Visible only to the owner and the claimant. */
    @Transactional(readOnly = true)
    public ClaimResponse get(Long userId, Long listingId) {
        Claim claim = claimRepository.findByListingId(listingId)
                .orElseThrow(() -> ApiException.notFound("CLAIM_NOT_FOUND", "This listing has no claim"));
        Long claimantId = claim.getClaimant().getId();
        if (!claim.getListing().isOwnedBy(userId) && !claimantId.equals(userId)) {
            throw ApiException.forbidden("NOT_A_PARTICIPANT", "Only the owner and the claimant can see the claim");
        }
        return new ClaimResponse(claim.getId(), listingId, claimantId, claim.getClaimant().getName(),
                claim.getListing().getStatus(), claim.getCreatedAt());
    }

    private static ApiException alreadyTaken() {
        return ApiException.conflict("LISTING_ALREADY_CLAIMED", "This listing has already been claimed or reserved");
    }
}
