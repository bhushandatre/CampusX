package com.campusx.matching;

import com.campusx.common.ApiException;
import com.campusx.events.ListingCreatedEvent;
import com.campusx.listing.Listing;
import com.campusx.listing.ListingMapper;
import com.campusx.listing.ListingRepository;
import com.campusx.listing.ListingStatus;
import com.campusx.listing.ListingType;
import com.campusx.listing.LostFoundKind;
import com.campusx.listing.dto.ListingResponse;
import com.campusx.media.ImageService;
import com.campusx.notification.NotificationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Lost/found matching, driven by the listing.created Kafka event (see MatchConsumer), so posting a listing
 * never waits for matching.
 *
 * For a new LOST (or FOUND) listing: load up to 200 OPEN listings of the opposite kind posted within 14 days
 * by other people (one indexed query), score each, keep the top 3 above the threshold, store the pairs and
 * alert both owners.
 *
 * Idempotent: a replayed event finds the pair already stored (UNIQUE key) and the alert's DynamoDB key is
 * derived from the event id, so nobody is alerted twice.
 */
@Service
public class MatchingService {

    private static final Logger log = LoggerFactory.getLogger(MatchingService.class);
    static final int MAX_CANDIDATES = 200;
    static final int MAX_ALERTS = 3;

    private final ListingRepository listingRepository;
    private final ListingMatchRepository matchRepository;
    private final MatchScorer scorer;
    private final NotificationService notificationService;
    private final ListingMapper mapper;
    private final ImageService imageService;

    public MatchingService(ListingRepository listingRepository, ListingMatchRepository matchRepository,
                           MatchScorer scorer, NotificationService notificationService, ListingMapper mapper,
                           ImageService imageService) {
        this.listingRepository = listingRepository;
        this.matchRepository = matchRepository;
        this.scorer = scorer;
        this.notificationService = notificationService;
        this.mapper = mapper;
        this.imageService = imageService;
    }

    @Transactional
    public void onListingCreated(ListingCreatedEvent event) {
        if (event.kind() == null) {
            return;   // SALE listings are not matched
        }
        Listing listing = listingRepository.findWithDetailsById(event.listingId()).orElse(null);
        if (listing == null || listing.getStatus() != ListingStatus.OPEN) {
            return;
        }
        var candidates = listingRepository.findByTypeAndKindAndStatusAndCreatedAtAfterAndOwnerIdNot(
                ListingType.LOST_FOUND, listing.getKind().opposite(), ListingStatus.OPEN,
                listing.getCreatedAt().minus(MatchScorer.WINDOW), listing.getOwner().getId(),
                PageRequest.of(0, MAX_CANDIDATES, Sort.by(Sort.Order.desc("createdAt"))));

        List<Scored> best = candidates.stream()
                .map(c -> new Scored(c, scorer.score(listing, c)))
                .filter(s -> s.result.isMatch())
                .sorted(Comparator.comparingInt((Scored s) -> s.result.score()).reversed())
                .limit(MAX_ALERTS)
                .toList();

        for (Scored s : best) {
            Listing lost = listing.getKind() == LostFoundKind.LOST ? listing : s.candidate;
            Listing found = lost == listing ? s.candidate : listing;
            if (save(lost, found, s.result)) {
                alert(event, listing, s.candidate, s.result.score());
            }
        }
        log.info("Listing {} ({}): {} candidates, {} matches", listing.getId(), listing.getKind(), candidates.size(), best.size());
    }

    /** Possible matches for one of the caller's own lost/found listings, best first. */
    @Transactional(readOnly = true)
    public List<MatchResponse> matchesFor(Long userId, Long listingId) {
        Listing listing = listingRepository.findById(listingId)
                .orElseThrow(() -> ApiException.notFound("LISTING_NOT_FOUND", "Listing " + listingId + " not found"));
        if (!listing.isOwnedBy(userId)) {
            throw ApiException.forbidden("NOT_LISTING_OWNER", "Only the owner can see matches for this listing");
        }
        List<ListingMatch> matches = matchRepository.findAllFor(listingId);
        List<Long> otherIds = matches.stream().map(m -> m.otherThan(listingId)).toList();
        Map<Long, Listing> others = listingRepository.findAllById(otherIds).stream()
                .collect(Collectors.toMap(Listing::getId, Function.identity()));
        Map<Long, String> covers = imageService.coverUrls(otherIds);
        return matches.stream()
                .filter(m -> others.containsKey(m.otherThan(listingId)))
                .map(m -> {
                    ListingResponse other = mapper.toResponse(others.get(m.otherThan(listingId)));
                    String cover = covers.get(other.id());
                    if (cover != null) {
                        other = ListingResponse.copyWithImageUrls(other, List.of(cover));
                    }
                    return new MatchResponse(other, m.getScore(), Arrays.asList(m.getReasons().split("\\|")));
                })
                .toList();
    }

    private boolean save(Listing lost, Listing found, MatchScorer.Result result) {
        if (matchRepository.existsByLostListingIdAndFoundListingId(lost.getId(), found.getId())) {
            return false;
        }
        try {
            matchRepository.saveAndFlush(new ListingMatch(lost.getId(), found.getId(), result.score(),
                    String.join("|", result.reasons())));
            return true;
        } catch (DataIntegrityViolationException raceWithReplay) {
            return false;
        }
    }

    private void alert(ListingCreatedEvent event, Listing newListing, Listing existing, int score) {
        boolean newIsLost = newListing.getKind() == LostFoundKind.LOST;
        // Owner of the older post: someone just posted the other half.
        notificationService.onPossibleMatch(existing.getOwner().getId(), existing.getId(), event,
                (newIsLost ? "Someone lost an item like the one you found: " : "Someone may have found your item: ")
                        + newListing.getTitle() + " (" + score + "% match)");
        // Owner of the new post: here is an existing post that looks like yours.
        notificationService.onPossibleMatch(newListing.getOwner().getId(), newListing.getId(), event,
                (newIsLost ? "This found item may be yours: " : "This may be the owner's post: ")
                        + existing.getTitle() + " (" + score + "% match)");
    }

    private record Scored(Listing candidate, MatchScorer.Result result) {
    }
}
