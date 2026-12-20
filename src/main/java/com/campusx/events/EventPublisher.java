package com.campusx.events;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import tools.jackson.databind.json.JsonMapper;

/**
 * Bridges in-process Spring events to Kafka.
 *
 * Services call ApplicationEventPublisher.publishEvent(...) inside their transaction. These listeners run
 * only AFTER the MySQL transaction COMMITS, so we never announce a claim that was rolled back.
 * fallbackExecution = true also runs them when there is no transaction (messages live in DynamoDB).
 *
 * Remaining gap: if the app crashes after commit but before Kafka acknowledges, the event is lost.
 * The stronger fix is the transactional outbox: write the event into an outbox table in the SAME
 * transaction, and have a relay (poller or Debezium CDC) publish it to Kafka, giving at-least-once delivery.
 */
@Component
public class EventPublisher {

    private static final Logger log = LoggerFactory.getLogger(EventPublisher.class);

    private final KafkaTemplate<String, String> kafka;
    private final JsonMapper jsonMapper;

    public EventPublisher(KafkaTemplate<String, String> kafka, JsonMapper jsonMapper) {
        this.kafka = kafka;
        this.jsonMapper = jsonMapper;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void on(ListingCreatedEvent event) {
        send(Topics.LISTING_CREATED, String.valueOf(event.listingId()), event);
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void on(ListingClaimedEvent event) {
        send(Topics.LISTING_CLAIMED, String.valueOf(event.listingId()), event);
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void on(ClaimUpdatedEvent event) {
        send(Topics.CLAIM_UPDATED, String.valueOf(event.listingId()), event);
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void on(MessageSentEvent event) {
        send(Topics.MESSAGE_SENT, event.conversationId(), event);
    }

    private void send(String topic, String key, Object event) {
        // send() is asynchronous: it returns a CompletableFuture, so the HTTP request does not wait for Kafka.
        kafka.send(topic, key, jsonMapper.writeValueAsString(event))
                .whenComplete((result, ex) -> {
                    if (ex != null) {
                        log.error("Failed to publish to {} key={}", topic, key, ex);
                    } else {
                        log.debug("Published to {} partition={} offset={}", topic,
                                result.getRecordMetadata().partition(), result.getRecordMetadata().offset());
                    }
                });
    }
}
