package com.campusx.notification;

import com.campusx.common.ApiException;
import com.campusx.common.CursorPage;
import com.campusx.push.PushService;
import com.campusx.events.ClaimUpdatedEvent;
import com.campusx.events.ListingClaimedEvent;
import com.campusx.events.MessageSentEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Instant;

@Service
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    private final NotificationRepository repository;
    private final PushService push;

    public NotificationService(NotificationRepository repository, PushService push) {
        this.repository = repository;
        this.push = push;
    }

    public void onListingClaimed(ListingClaimedEvent e) {
        boolean sale = "SALE".equals(e.listingType());
        NotificationType type = sale ? NotificationType.LISTING_RESERVED : NotificationType.LISTING_CLAIMED;
        String text = (sale ? "Someone reserved your listing: " : "Someone claimed your listing: ") + e.title();
        store(e.ownerId(), e.occurredAt(), e.eventId(), type, e.listingId(), text);
    }

    public void onClaimUpdated(ClaimUpdatedEvent e) {
        switch (e.change()) {
            case REQUESTED -> store(e.recipientId(), e.occurredAt(), e.eventId(), NotificationType.CLAIM_REQUESTED,
                    e.listingId(), e.actorName() + " says the item you found is theirs: " + e.title()
                            + ". Check their answer.");
            case APPROVED -> store(e.recipientId(), e.occurredAt(), e.eventId(), NotificationType.CLAIM_APPROVED,
                    e.listingId(), "Your claim was approved: " + e.title() + ". Message the finder to collect it.");
            case REJECTED -> store(e.recipientId(), e.occurredAt(), e.eventId(), NotificationType.CLAIM_REJECTED,
                    e.listingId(), "Your claim was not accepted: " + e.title());
        }
    }

    /** Key "expired-{listingId}": a listing expires once, so a re-run of the job cannot notify twice. */
    public void onListingExpired(Long ownerId, Long listingId, String title, Instant at) {
        store(ownerId, at, "expired-" + listingId, NotificationType.LISTING_EXPIRED, listingId,
                "Your post was closed after 30 days: " + title + ". Post it again if you still need it.");
    }

    public void onMessageSent(MessageSentEvent e) {
        store(e.recipientId(), e.occurredAt(), e.eventId(), NotificationType.NEW_MESSAGE, e.listingId(),
                "New message: " + e.preview());
    }

    /** listingId is the recipient's own listing, so tapping the alert opens it and its matches. */
    public void onPossibleMatch(Long userId, Long listingId, String eventId, Instant occurredAt, String text) {
        // eventId + listingId keeps the key unique per recipient and stable across replays
        store(userId, occurredAt, eventId + "-" + listingId, NotificationType.POSSIBLE_MATCH, listingId, text);
    }

    public void onImageRejected(Long ownerId, Long listingId, String eventId, Instant at, String reason) {
        store(ownerId, at, eventId, NotificationType.IMAGE_REJECTED, listingId,
                "A photo was removed from your post: " + reason);
    }

    /** Generic entry point for features that build their own text; key must be stable for replays. */
    public void notify(Long userId, NotificationType type, Long listingId, String key, Instant at, String text) {
        store(userId, at, key, type, listingId, text);
    }

    public CursorPage<NotificationResponse> list(Long userId, String cursor, int limit) {
        return repository.findByUser(userId, cursor, limit);
    }

    public void markRead(Long userId, String createdAt) {
        if (!repository.markRead(userId, createdAt)) {
            throw ApiException.notFound("NOTIFICATION_NOT_FOUND", "Notification not found");
        }
    }

    /** Sort key built from the event, so a replayed event maps to the same item. */
    static String sortKey(Instant occurredAt, String eventId) {
        return occurredAt.toString() + "_" + eventId;
    }

    private void store(Long userId, Instant occurredAt, String eventId, NotificationType type, Long listingId,
                       String text) {
        boolean stored = repository.putIfAbsent(userId, sortKey(occurredAt, eventId), type, listingId, text);
        if (!stored) {
            log.info("Duplicate event {} ignored (already notified)", eventId);
            return;   // a replayed event must not buzz the phone twice either
        }
        push.sendToUser(userId, "CampusX", text, listingId == null ? "/alerts" : "/listings/" + listingId);
    }
}
