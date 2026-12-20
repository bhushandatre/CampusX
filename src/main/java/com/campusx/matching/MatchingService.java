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
import com.campusx.media.ListingImage;
import com.campusx.media.ListingImageRepository;
import com.campusx.media.PerceptualHash;
import com.campusx.notification.NotificationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import com.campusx.listing.ListingCache;
import com.campusx.mail.Emails;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import java.time.Clock;
import org.springframework.transaction.support.TransactionTemplate;
import java.time.Duration;
import java.time.Instant;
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
    private final ListingImageRepository imageRepository;

    static final int EMAIL_THRESHOLD = 95;

    private final Emails emails;
    private final ApplicationEventPublisher events;
    private final ListingCache cache;
    private final Clock clock;
    private final TransactionTemplate tx;

    public MatchingService(TransactionTemplate tx, Emails emails, ApplicationEventPublisher events, ListingCache cache, Clock clock,
                           ListingRepository listingRepository, ListingMatchRepository matchRepository,
                           MatchScorer scorer, NotificationService notificationService, ListingMapper mapper,
                           ImageService imageService, ListingImageRepository imageRepository) {
        this.imageRepository = imageRepository;
        this.tx = tx;
        this.emails = emails;
        this.events = events;
        this.cache = cache;
        this.clock = clock;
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
        match(event.listingId(), event.eventId(), event.occurredAt());
    }

    /**
     * A photo of this listing was hashed by the image worker: match again, now with photo similarity.
     * New pairs are stored and alerted as usual; a stored pair whose score went up is updated quietly.
     */
    @Transactional
    public void onPhotoReady(Long listingId, String eventId, Instant occurredAt) {
        match(listingId, eventId, occurredAt);
    }

    private void match(Long listingId, String eventId, Instant occurredAt) {
        Listing listing = listingRepository.findWithDetailsById(listingId).orElse(null);
        if (listing == null || listing.getKind() == null || listing.getStatus() != ListingStatus.OPEN || listing.isHidden()) {
            return;
        }
        var candidates = listingRepository.findByTypeAndKindAndStatusAndCreatedAtAfterAndOwnerIdNot(
                ListingType.LOST_FOUND, listing.getKind().opposite(), ListingStatus.OPEN,
                listing.getCreatedAt().minus(MatchScorer.WINDOW), listing.getOwner().getId(),
                PageRequest.of(0, MAX_CANDIDATES, Sort.by(Sort.Order.desc("createdAt"))));
        Map<Long, Integer> photoDistance = photoDistances(listing.getId(),
                candidates.stream().map(Listing::getId).toList());

        List<Scored> best = candidates.stream()
                .filter(c -> !c.isHidden())
                .map(c -> new Scored(c, scorer.score(listing, c, photoDistance.get(c.getId()))))
                .filter(s -> s.result.isMatch())
                .sorted(Comparator.comparingInt((Scored s) -> s.result.score()).reversed())
                .limit(MAX_ALERTS)
                .toList();

        for (Scored s : best) {
            Listing lost = listing.getKind() == LostFoundKind.LOST ? listing : s.candidate;
            Listing found = lost == listing ? s.candidate : listing;
            if (save(lost, found, s.result)) {
                alert(eventId, occurredAt, listing, s.candidate, s.result.score());
            }
        }
        log.info("Listing {} ({}): {} candidates, {} matches", listing.getId(), listing.getKind(), candidates.size(), best.size());
    }

    /** candidateId -> smallest Hamming distance between any photo of the listing and any photo of the candidate. */
    private Map<Long, Integer> photoDistances(Long listingId, List<Long> candidateIds) {
        if (candidateIds.isEmpty()) {
            return Map.of();
        }
        List<Long> ids = new java.util.ArrayList<>(candidateIds);
        ids.add(listingId);
        var hashed = imageRepository.findHashed(ids);
        List<Long> mine = hashed.stream().filter(i -> i.getListingId().equals(listingId)).map(ListingImage::getDhash).toList();
        if (mine.isEmpty()) {
            return Map.of();
        }
        Map<Long, Integer> best = new java.util.HashMap<>();
        for (ListingImage other : hashed) {
            if (other.getListingId().equals(listingId)) {
                continue;
            }
            for (long h : mine) {
                best.merge(other.getListingId(), PerceptualHash.distance(h, other.getDhash()), Math::min);
            }
        }
        return best;
    }

    private void emailIfWanted(Listing mine, Listing other, int score) {
        var owner = mine.getOwner();
        if (owner.isEmailAlerts() && owner.isEmailVerified() && !owner.isBanned()) {
            events.publishEvent(emails.strongMatch(owner.getEmail(), owner.getName(), mine.getId(), mine.getTitle(),
                    other.getTitle(), score));
        }
    }

    /** "Email me a match update in N days" on the caller's own open lost/found post; null days cancels it. */
    @Transactional
    public Instant setReminder(Long userId, Long listingId, Integer days) {
        Listing listing = listingRepository.findWithDetailsById(listingId)
                .orElseThrow(() -> ApiException.notFound("LISTING_NOT_FOUND", "Listing " + listingId + " not found"));
        if (!listing.isOwnedBy(userId)) {
            throw ApiException.forbidden("NOT_LISTING_OWNER", "Only the owner can set a reminder");
        }
        if (listing.getType() != ListingType.LOST_FOUND || listing.getStatus() != ListingStatus.OPEN) {
            throw ApiException.badRequest("REMINDER_NOT_ALLOWED", "Reminders are for open lost and found posts");
        }
        Instant at = days == null ? null : clock.instant().plus(Duration.ofDays(days));
        listing.setMatchEmailAt(at);
        cache.evictAfterCommit(listingId);
        return at;
    }

    /**
     * Runs every minute on ONE instance (ShedLock). Sends each due reminder once: the column is cleared in the
     * same transaction that writes the email event to the outbox.
     */
    @Scheduled(fixedDelayString = "${campusx.matching.reminder-poll:60s}")
    @SchedulerLock(name = "matchReminders", lockAtMostFor = "5m")
    public void scheduledReminders() {
        sendDueReminders();
    }

    /** Public for tests; runs in its own transaction (TransactionTemplate, since it is also self-invoked). */
    public int sendDueReminders() {
        Integer sent = tx.execute(status -> sendDueRemindersInTx());
        return sent == null ? 0 : sent;
    }

    private int sendDueRemindersInTx() {
        List<Listing> due = listingRepository.findDueReminders(clock.instant(), PageRequest.of(0, 100));
        for (Listing listing : due) {
            listing.setMatchEmailAt(null);
            var owner = listing.getOwner();
            if (listing.getStatus() != ListingStatus.OPEN || listing.isHidden() || !owner.isEmailVerified()
                    || owner.isBanned()) {
                continue;
            }
            List<MatchResponse> matches = matchesFor(owner.getId(), listing.getId());
            List<String> lines = matches.stream()
                    .map(m -> "  - " + m.listing().title() + " (" + m.score() + "% match)").toList();
            events.publishEvent(emails.matchDigest(owner.getEmail(), owner.getName(), listing.getId(),
                    listing.getTitle(), lines));
            cache.evictAfterCommit(listing.getId());
        }
        return due.size();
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
        var existing = matchRepository.findByLostListingIdAndFoundListingId(lost.getId(), found.getId());
        if (existing.isPresent()) {
            existing.get().raiseTo(result.score(), String.join("|", result.reasons()));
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

    private void alert(String eventId, Instant occurredAt, Listing newListing, Listing existing, int score) {
        if (score >= EMAIL_THRESHOLD) {
            // Email only near-certain matches, so inboxes are not flooded; everything else is an in-app alert.
            emailIfWanted(existing, newListing, score);
            emailIfWanted(newListing, existing, score);
        }
        boolean newIsLost = newListing.getKind() == LostFoundKind.LOST;
        // Owner of the older post: someone just posted the other half.
        notificationService.onPossibleMatch(existing.getOwner().getId(), existing.getId(), eventId, occurredAt,
                (newIsLost ? "Someone lost an item like the one you found: " : "Someone may have found your item: ")
                        + newListing.getTitle() + " (" + score + "% match)");
        // Owner of the new post: here is an existing post that looks like yours.
        notificationService.onPossibleMatch(newListing.getOwner().getId(), newListing.getId(), eventId, occurredAt,
                (newIsLost ? "This found item may be yours: " : "This may be the owner's post: ")
                        + existing.getTitle() + " (" + score + "% match)");
    }

    private record Scored(Listing candidate, MatchScorer.Result result) {
    }
}
