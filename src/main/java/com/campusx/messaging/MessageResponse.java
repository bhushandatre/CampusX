package com.campusx.messaging;

public record MessageResponse(String conversationId, String sentAt, Long senderId, String body) {
}
