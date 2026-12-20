package com.campusx.events;

import java.time.Instant;

public record MessageSentEvent(String eventId, String conversationId, Long listingId, Long senderId, Long recipientId,
                               String preview, Instant occurredAt) {
}
