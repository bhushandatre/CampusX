package com.campusx.realtime;

import com.campusx.events.MessageSentEvent;
import com.campusx.events.Topics;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;

/**
 * Delivers new chat messages to open WebSockets.
 *
 * The recipient may be connected to ANY app instance, so every instance must see every message.
 * A normal consumer group would split the partitions between instances; instead each instance joins its
 * own random group ("broadcast" consumption) and starts at the latest offset, since old messages are
 * already in DynamoDB. Each instance then pushes only to the sockets it holds.
 * Alternative: Redis pub/sub, or a managed service (API Gateway WebSockets) holding the connections.
 */
@Component
public class RealtimeFanout {

    private final RealtimeSessions sessions;
    private final JsonMapper jsonMapper;

    public RealtimeFanout(RealtimeSessions sessions, JsonMapper jsonMapper) {
        this.sessions = sessions;
        this.jsonMapper = jsonMapper;
    }

    @KafkaListener(topics = Topics.MESSAGE_SENT, groupId = "campusx-ws-#{T(java.util.UUID).randomUUID()}",
            properties = "auto.offset.reset=latest")
    public void onMessageSent(ConsumerRecord<String, String> record) {
        MessageSentEvent e = jsonMapper.readValue(record.value(), MessageSentEvent.class);
        String json = jsonMapper.writeValueAsString(Map.of("type", "message", "conversationId", e.conversationId(),
                "listingId", e.listingId(), "senderId", e.senderId(), "preview", e.preview()));
        sessions.send(e.recipientId(), json);
        sessions.send(e.senderId(), json);   // the sender's other tabs and devices
    }
}
