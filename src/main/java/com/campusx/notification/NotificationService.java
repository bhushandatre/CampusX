package com.campusx.notification;

import com.campusx.common.ApiException;
import com.campusx.common.CursorPage;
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

    public NotificationService(NotificationRepository repository) {
        this.repository = repository;
    }

    public void onListingClaimed(ListingClaimedEvent e) {
        boolean sale = "SALE".equals(e.listingType());
        NotificationType type = sale ? NotificationType.LISTING_RESERVED : NotificationType.LISTING_CLAIMED;
        String text = (sale ? "Someone reserved your listing: " : "Someone claimed your listing: ") + e.title();
        store(e.ownerId(), e.occurredAt(), e.eventId(), type, e.listingId(), text);
    }

    public void onMessageSent(MessageSentEvent e) {
        store(e.recipientId(), e.occurredAt(), e.eventId(), NotificationType.NEW_MESSAGE, e.listingId(),
                "New message: " + e.preview());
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
        }
    }
}
