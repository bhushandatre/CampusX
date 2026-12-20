package com.campusx.messaging;

public record ConversationResponse(String conversationId, Long listingId, Long otherUserId, String lastMessageAt,
                                   String lastMessagePreview) {
}
