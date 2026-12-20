package com.campusx.notification;

import com.campusx.events.ListingClaimedEvent;
import com.campusx.events.Topics;
import com.campusx.support.IntegrationTest;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

class NotificationPipelineTest extends IntegrationTest {

    @Autowired
    NotificationService notificationService;
    @Autowired
    KafkaTemplate<String, String> kafkaTemplate;
    @Autowired
    ConsumerFactory<String, String> consumerFactory;

    @Test
    void replayedEventNotifiesOnlyOnce() {
        long ownerId = 900_000L + System.nanoTime() % 100_000;
        var event = new ListingClaimedEvent(UUID.randomUUID().toString(), 1L, ownerId, 2L, "SALE", "Bike",
                Instant.parse("2027-01-20T10:00:00Z"));

        notificationService.onListingClaimed(event);
        notificationService.onListingClaimed(event);   // same event delivered again

        var page = notificationService.list(ownerId, null, 10);
        assertThat(page.items()).hasSize(1);
        assertThat(page.items().get(0).type()).isEqualTo(NotificationType.LISTING_RESERVED);
    }

    @Test
    void poisonMessageEndsUpInDeadLetterTopic() {
        String key = "poison-" + UUID.randomUUID();
        try (Consumer<String, String> consumer = consumerFactory.createConsumer("dlt-test-" + key, null)) {
            consumer.subscribe(List.of(Topics.LISTING_CLAIMED + Topics.DLT_SUFFIX));
            kafkaTemplate.send(Topics.LISTING_CLAIMED, key, "this is not json");

            await().atMost(Duration.ofSeconds(30)).until(() -> {
                ConsumerRecords<String, String> records = consumer.poll(Duration.ofMillis(500));
                for (var r : records) {
                    if (key.equals(r.key())) {
                        return true;
                    }
                }
                return false;
            });
        }
    }

    @Test
    void cursorPaginationOverNotifications() {
        long userId = 800_000L + System.nanoTime() % 100_000;
        for (int i = 0; i < 3; i++) {
            notificationService.onListingClaimed(new ListingClaimedEvent(UUID.randomUUID().toString(), (long) i,
                    userId, 2L, "LOST_FOUND", "Item " + i, Instant.parse("2027-01-20T10:00:0" + i + "Z")));
        }
        var first = notificationService.list(userId, null, 2);
        assertThat(first.items()).extracting(NotificationResponse::listingId).containsExactly(2L, 1L);
        var second = notificationService.list(userId, first.nextCursor(), 2);
        assertThat(second.items()).extracting(NotificationResponse::listingId).containsExactly(0L);
        assertThat(Map.of("next", String.valueOf(second.nextCursor()))).containsEntry("next", "null");
    }
}
