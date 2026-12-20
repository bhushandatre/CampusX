package com.campusx.notification;

import com.campusx.events.ClaimUpdatedEvent;
import com.campusx.events.ListingClaimedEvent;
import com.campusx.events.MessageSentEvent;
import com.campusx.events.Topics;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Consumer group "campusx-notifications". Kafka assigns each partition to exactly one consumer in the
 * group; running the app twice splits the 3 partitions between the two instances.
 *
 * Delivery is at-least-once: the offset is committed after this method returns, so a crash mid-way
 * means the record is delivered again. That is safe because NotificationService writes idempotently.
 * An exception here triggers the retry + dead-letter policy in KafkaConfig.
 */
@Component
public class NotificationConsumer {

    private static final Logger log = LoggerFactory.getLogger(NotificationConsumer.class);

    private final NotificationService notificationService;
    private final JsonMapper jsonMapper;

    public NotificationConsumer(NotificationService notificationService, JsonMapper jsonMapper) {
        this.notificationService = notificationService;
        this.jsonMapper = jsonMapper;
    }

    @KafkaListener(topics = Topics.LISTING_CLAIMED)
    public void onListingClaimed(ConsumerRecord<String, String> record) {
        notificationService.onListingClaimed(jsonMapper.readValue(record.value(), ListingClaimedEvent.class));
    }

    @KafkaListener(topics = Topics.CLAIM_UPDATED)
    public void onClaimUpdated(ConsumerRecord<String, String> record) {
        notificationService.onClaimUpdated(jsonMapper.readValue(record.value(), ClaimUpdatedEvent.class));
    }

    @KafkaListener(topics = Topics.MESSAGE_SENT)
    public void onMessageSent(ConsumerRecord<String, String> record) {
        notificationService.onMessageSent(jsonMapper.readValue(record.value(), MessageSentEvent.class));
    }

    /** Dead letters are only logged; an operator can replay them to the main topic after a fix. */
    @KafkaListener(topics = {Topics.LISTING_CREATED + Topics.DLT_SUFFIX, Topics.LISTING_CLAIMED + Topics.DLT_SUFFIX,
            Topics.MESSAGE_SENT + Topics.DLT_SUFFIX, Topics.CLAIM_UPDATED + Topics.DLT_SUFFIX,
            Topics.EMAIL_REQUESTED + Topics.DLT_SUFFIX, Topics.IMAGE_UPLOADED + Topics.DLT_SUFFIX,
            Topics.PRICE_DROPPED + Topics.DLT_SUFFIX},
            groupId = "campusx-dlt-logger")
    public void onDeadLetter(ConsumerRecord<String, String> record) {
        log.error("DEAD LETTER topic={} key={} value={}", record.topic(), record.key(), record.value());
    }
}
