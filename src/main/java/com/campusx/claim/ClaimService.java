package com.campusx.claim;

import com.campusx.common.ApiException;
import com.campusx.events.ClaimUpdatedEvent;
import com.campusx.events.ClaimUpdatedEvent.Change;
import com.campusx.events.ListingClaimedEvent;
import com.campusx.listing.Listing;
import com.campusx.listing.ListingCache;
import com.campusx.listing.ListingRepository;
import com.campusx.listing.ListingStatus;
import com.campusx.listing.ListingType;
import com.campusx.listing.LostFoundKind;
import com.campusx.user.User;
import com.campusx.user.UserRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Two flows:
 *
 * SALE (reserve): first come, first served. The listing moves to RESERVED in the same transaction.
 *
 * FOUND item (claim): anyone can send a request, optionally answering the finder's verification question
 * ("What name is written on the back?"). The listing stays OPEN. The finder reads the answers and approves
 * one request; that moves the listing to CLAIMED and rejects the other pending requests. This stops a stranger
 * from taking an item just by tapping first.
 *
 * Races (two buyers reserving, or the finder approving two requests from two tabs) are settled the same way:
 * 1. Both read the listing at version N with status OPEN.
 * 2. Both flush: UPDATE listings SET status=?, version=N+1 WHERE id=? AND version=N.
 * 3. The second UPDATE matches 0 rows, Hibernate throws an optimistic lock failure -> 409.
 * 4. Backstop in the schema: at most one APPROVED claim per listing (unique generated column, see V3).
 *
 * Why optimistic and not pessimistic (SELECT ... FOR UPDATE)? Conflicts are rare and requests are short,
 * so we avoid holding row locks; the loser fails fast instead of queueing.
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
    public ClaimResponse claim(Long userId, Long listingId, String answer) {
        Listing listing = findListing(listingId);
        if (listing.isOwnedBy(userId)) {
            throw ApiException.badRequest("OWN_LISTING", "You cannot claim or reserve your own listing");
        }
        if (listing.getStatus() != ListingStatus.OPEN) {
            throw alreadyTaken();
        }
        User user = userRepository.findById(userId)
                .orElseThrow(() -> ApiException.notFound("USER_NOT_FOUND", "User not found"));
        return listing.getType() == ListingType.SALE ? reserve(listing, user) : request(listing, user, answer);
    }

    /** An accepted offer reserves the item for that buyer, with the same race protection as "Reserve". */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public ClaimResponse reserveFor(Listing listing, User buyer) {
        if (listing.getStatus() != ListingStatus.OPEN) {
            throw alreadyTaken();
        }
        return reserve(listing, buyer);
    }

    private ClaimResponse reserve(Listing listing, User buyer) {
        listing.markTaken();
        try {
            listingRepository.saveAndFlush(listing);   // version check happens here
            Claim claim = claimRepository.saveAndFlush(Claim.reservation(listing, buyer));
            cache.evictAfterCommit(listing.getId());
            // Sent to Kafka only if this transaction commits (EventPublisher, AFTER_COMMIT).
            events.publishEvent(new ListingClaimedEvent(UUID.randomUUID().toString(), listing.getId(),
                    listing.getOwner().getId(), buyer.getId(), listing.getType().name(), listing.getTitle(),
                    claim.getCreatedAt()));
            return ClaimResponse.of(claim);
        } catch (ObjectOptimisticLockingFailureException | DataIntegrityViolationException ex) {
            // Another request won the race between our read and our write.
            throw alreadyTaken();
        }
    }

    private ClaimResponse request(Listing listing, User claimant, String answer) {
        if (listing.getKind() == LostFoundKind.LOST) {
            throw ApiException.badRequest("NOT_CLAIMABLE",
                    "This is someone's lost item. If you found it, message them instead");
        }
        String trimmed = answer == null || answer.isBlank() ? null : answer.trim();
        if (listing.getVerificationQuestion() != null && trimmed == null) {
            throw ApiException.badRequest("ANSWER_REQUIRED",
                    "Answer the finder's question so they can check the item is yours");
        }
        Claim existing = claimRepository.findByListingIdAndClaimantId(listing.getId(), claimant.getId()).orElse(null);
        if (existing != null && existing.getStatus() != ClaimStatus.CANCELLED) {
            throw alreadyRequested();
        }
        Claim claim;
        try {
            if (existing != null) {
                existing.reopen(trimmed);   // asked, withdrew, now asking again
                claim = claimRepository.saveAndFlush(existing);
            } else {
                claim = claimRepository.saveAndFlush(Claim.request(listing, claimant, trimmed));
            }
        } catch (DataIntegrityViolationException ex) {
            throw alreadyRequested();   // double tap: two requests from the same person at once
        }
        publish(listing, listing.getOwner().getId(), Change.REQUESTED, claimant.getName(), claim.getCreatedAt());
        return ClaimResponse.of(claim);
    }

    @Transactional
    public ClaimResponse approve(Long ownerId, Long listingId, Long claimId) {
        Claim claim = findOwnersClaim(ownerId, listingId, claimId);
        Listing listing = claim.getListing();
        if (listing.getStatus() != ListingStatus.OPEN) {
            throw alreadyTaken();
        }
        claim.approve();
        listing.markTaken();
        List<Claim> others = claimRepository.findByListingIdAndStatusAndIdNot(listingId, ClaimStatus.PENDING, claimId);
        others.forEach(Claim::reject);
        try {
            listingRepository.saveAndFlush(listing);   // flushes the claims too; version check happens here
        } catch (ObjectOptimisticLockingFailureException | DataIntegrityViolationException ex) {
            throw alreadyTaken();
        }
        cache.evictAfterCommit(listingId);
        publish(listing, claim.getClaimant().getId(), Change.APPROVED, null, claim.getDecidedAt());
        others.forEach(o -> publish(listing, o.getClaimant().getId(), Change.REJECTED, null, o.getDecidedAt()));
        return ClaimResponse.of(claim);
    }

    @Transactional
    public ClaimResponse reject(Long ownerId, Long listingId, Long claimId) {
        Claim claim = findOwnersClaim(ownerId, listingId, claimId);
        claim.reject();
        claimRepository.saveAndFlush(claim);
        publish(claim.getListing(), claim.getClaimant().getId(), Change.REJECTED, null, claim.getDecidedAt());
        return ClaimResponse.of(claim);
    }

    /** The claimant withdraws their pending request. */
    @Transactional
    public ClaimResponse withdraw(Long userId, Long listingId) {
        Claim claim = claimRepository.findByListingIdAndClaimantId(listingId, userId)
                .orElseThrow(() -> ApiException.notFound("CLAIM_NOT_FOUND", "You have no request on this listing"));
        claim.cancel();
        claimRepository.saveAndFlush(claim);
        return ClaimResponse.of(claim);
    }

    /** Owner: the approved claim (who took it). Anyone else: their own request, so they can see its status. */
    @Transactional(readOnly = true)
    public ClaimResponse get(Long userId, Long listingId) {
        Listing listing = findListing(listingId);
        var claim = listing.isOwnedBy(userId)
                ? claimRepository.findByListingIdAndStatus(listingId, ClaimStatus.APPROVED)
                : claimRepository.findByListingIdAndClaimantId(listingId, userId);
        return claim.map(ClaimResponse::of)
                .orElseThrow(() -> ApiException.notFound("CLAIM_NOT_FOUND", "No claim to show for this listing"));
    }

    @Transactional(readOnly = true)
    public List<ClaimResponse> list(Long ownerId, Long listingId) {
        Listing listing = findListing(listingId);
        if (!listing.isOwnedBy(ownerId)) {
            throw notOwner();
        }
        return claimRepository.findByListingIdOrderByCreatedAtDesc(listingId).stream()
                .filter(c -> c.getStatus() != ClaimStatus.CANCELLED)
                .map(ClaimResponse::of).toList();
    }

    private Claim findOwnersClaim(Long ownerId, Long listingId, Long claimId) {
        Claim claim = claimRepository.findWithDetailsById(claimId)
                .filter(c -> c.getListing().getId().equals(listingId))
                .orElseThrow(() -> ApiException.notFound("CLAIM_NOT_FOUND", "Claim request not found"));
        if (!claim.getListing().isOwnedBy(ownerId)) {
            throw notOwner();
        }
        return claim;
    }

    private Listing findListing(Long listingId) {
        return listingRepository.findWithDetailsById(listingId)
                .orElseThrow(() -> ApiException.notFound("LISTING_NOT_FOUND", "Listing " + listingId + " not found"));
    }

    private void publish(Listing listing, Long recipientId, Change change, String actorName, Instant at) {
        events.publishEvent(new ClaimUpdatedEvent(UUID.randomUUID().toString(), listing.getId(), recipientId, change,
                listing.getTitle(), actorName, at));
    }

    private static ApiException notOwner() {
        return ApiException.forbidden("NOT_LISTING_OWNER", "Only the person who posted this can see and decide claims");
    }

    private static ApiException alreadyRequested() {
        return ApiException.conflict("ALREADY_REQUESTED", "You already asked to claim this item");
    }

    private static ApiException alreadyTaken() {
        return ApiException.conflict("LISTING_ALREADY_CLAIMED", "This listing has already been claimed or reserved");
    }
}
