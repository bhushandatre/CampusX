package com.campusx.config;

import com.campusx.events.Topics;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.TopicPartition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

/**
 * Topics and consumer error handling.
 *
 * Partitions: 3 per topic, so up to 3 consumer instances in the same group can share the work.
 * Ordering is guaranteed only within a partition; keying by listingId / conversationId keeps all events
 * of one listing or conversation in order. More partitions = more parallelism but more open files and
 * slower rebalances; 3 is plenty for one campus. Replication factor 1 because we run one broker.
 *
 * Errors: a failing record is retried twice more (3 attempts total, 1 s apart); then it is published to
 * <topic>.DLT and the consumer moves on, so one poison message cannot block the partition forever.
 */
@Configuration
public class KafkaConfig {

    private static final Logger log = LoggerFactory.getLogger(KafkaConfig.class);

    @Bean
    public KafkaAdmin.NewTopics campusxTopics(@Value("${campusx.kafka.partitions:3}") int partitions) {
        return new KafkaAdmin.NewTopics(
                topic(Topics.LISTING_CREATED, partitions),
                topic(Topics.LISTING_CLAIMED, partitions),
                topic(Topics.MESSAGE_SENT, partitions),
                topic(Topics.CLAIM_UPDATED, partitions),
                topic(Topics.EMAIL_REQUESTED, partitions),
                topic(Topics.EMAIL_REQUESTED + Topics.DLT_SUFFIX, partitions),
                topic(Topics.CLAIM_UPDATED + Topics.DLT_SUFFIX, partitions),
                topic(Topics.LISTING_CREATED + Topics.DLT_SUFFIX, partitions),
                topic(Topics.LISTING_CLAIMED + Topics.DLT_SUFFIX, partitions),
                topic(Topics.MESSAGE_SENT + Topics.DLT_SUFFIX, partitions),
                topic(Topics.IMAGE_UPLOADED, partitions),
                topic(Topics.IMAGE_UPLOADED + Topics.DLT_SUFFIX, partitions),
                topic(Topics.PRICE_DROPPED, partitions),
                topic(Topics.PRICE_DROPPED + Topics.DLT_SUFFIX, partitions));
    }

    private static NewTopic topic(String name, int partitions) {
        return TopicBuilder.name(name).partitions(partitions).replicas(1).build();
    }

    /** Boot picks up a single CommonErrorHandler bean and applies it to every @KafkaListener. */
    @Bean
    public DefaultErrorHandler kafkaErrorHandler(KafkaTemplate<String, String> template) {
        var recoverer = new DeadLetterPublishingRecoverer(template,
                (record, ex) -> {
                    log.warn("Sending record from {} to DLT after retries: {}", record.topic(), ex.getMessage());
                    // same partition number in the DLT keeps per-key ordering for replay
                    return new TopicPartition(record.topic() + Topics.DLT_SUFFIX, record.partition());
                });
        return new DefaultErrorHandler(recoverer, new FixedBackOff(1000L, 2L));
    }
}
