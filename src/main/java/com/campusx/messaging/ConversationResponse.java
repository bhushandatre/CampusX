package com.campusx.messaging;

/** otherUserName and listingTitle are filled from MySQL by MessageService (DynamoDB stores only ids). */
public record ConversationResponse(String conversationId, Long listingId, String listingTitle, Long otherUserId,
                                   String otherUserName, String lastMessageAt, String lastMessagePreview) {
}
