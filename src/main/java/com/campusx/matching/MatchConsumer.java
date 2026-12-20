package com.campusx.matching;

import com.campusx.events.ListingCreatedEvent;
import com.campusx.events.Topics;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Its own consumer group ("campusx-matcher"), separate from notifications: each group gets every event and
 * tracks its own offsets, so a slow matcher never delays claim/message alerts, and either can be scaled
 * or moved into its own service independently.
 */
@Component
public class MatchConsumer {

    private final MatchingService matchingService;
    private final JsonMapper jsonMapper;

    public MatchConsumer(MatchingService matchingService, JsonMapper jsonMapper) {
        this.matchingService = matchingService;
        this.jsonMapper = jsonMapper;
    }

    @KafkaListener(topics = Topics.LISTING_CREATED, groupId = "campusx-matcher")
    public void onListingCreated(ConsumerRecord<String, String> record) {
        matchingService.onListingCreated(jsonMapper.readValue(record.value(), ListingCreatedEvent.class));
    }
}
