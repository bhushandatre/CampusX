package com.campusx.events;

import com.campusx.outbox.OutboxWriter;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Bridges in-process Spring events to Kafka through the transactional outbox.
 *
 * Services call ApplicationEventPublisher.publishEvent(...) inside their transaction. These listeners run
 * just BEFORE the MySQL transaction commits and insert an outbox row in that same transaction, so the event
 * exists if and only if the data change committed. OutboxRelay then publishes the row to Kafka.
 * fallbackExecution = true also runs them when there is no transaction (messages live in DynamoDB);
 * the row is then inserted on its own.
 *
 * Before the outbox, events were sent AFTER_COMMIT straight to Kafka: a crash between commit and the
 * Kafka ack lost the event. Now the worst case is a duplicate, which consumers already ignore.
 */
@Component
public class EventPublisher {

    private final OutboxWriter outbox;

    public EventPublisher(OutboxWriter outbox) {
        this.outbox = outbox;
    }

    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT, fallbackExecution = true)
    public void on(ListingCreatedEvent event) {
        outbox.write(Topics.LISTING_CREATED, String.valueOf(event.listingId()), event);
    }

    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT, fallbackExecution = true)
    public void on(ListingClaimedEvent event) {
        outbox.write(Topics.LISTING_CLAIMED, String.valueOf(event.listingId()), event);
    }

    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT, fallbackExecution = true)
    public void on(ClaimUpdatedEvent event) {
        outbox.write(Topics.CLAIM_UPDATED, String.valueOf(event.listingId()), event);
    }

    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT, fallbackExecution = true)
    public void on(MessageSentEvent event) {
        outbox.write(Topics.MESSAGE_SENT, event.conversationId(), event);
    }

    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT, fallbackExecution = true)
    public void on(EmailRequestedEvent event) {
        outbox.write(Topics.EMAIL_REQUESTED, event.to(), event);
    }

    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT, fallbackExecution = true)
    public void on(ImageUploadedEvent event) {
        outbox.write(Topics.IMAGE_UPLOADED, String.valueOf(event.listingId()), event);
    }

    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT, fallbackExecution = true)
    public void on(PriceDroppedEvent event) {
        outbox.write(Topics.PRICE_DROPPED, String.valueOf(event.listingId()), event);
    }
}
