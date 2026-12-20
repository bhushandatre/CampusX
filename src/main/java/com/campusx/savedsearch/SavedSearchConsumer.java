package com.campusx.savedsearch;

import com.campusx.events.ListingCreatedEvent;
import com.campusx.events.Topics;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** Its own consumer group, so it reads every listing.created event independently of the matcher. */
@Component
public class SavedSearchConsumer {

    private final SavedSearchService service;
    private final JsonMapper jsonMapper;

    public SavedSearchConsumer(SavedSearchService service, JsonMapper jsonMapper) {
        this.service = service;
        this.jsonMapper = jsonMapper;
    }

    @KafkaListener(topics = Topics.LISTING_CREATED, groupId = "campusx-saved-search")
    public void onListingCreated(ConsumerRecord<String, String> record) {
        service.onListingCreated(jsonMapper.readValue(record.value(), ListingCreatedEvent.class));
    }
}
