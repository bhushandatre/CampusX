package com.campusx.messaging;

import com.campusx.common.ApiException;

/**
 * conversationId = listingId#smallerUserId#largerUserId.
 * Sorting the two user ids means both participants compute the same id, whoever writes first,
 * and the id itself tells us who may read the conversation.
 */
public record ConversationId(long listingId, long userA, long userB) {

    public static ConversationId of(long listingId, long user1, long user2) {
        return new ConversationId(listingId, Math.min(user1, user2), Math.max(user1, user2));
    }

    public static ConversationId parse(String value) {
        String[] parts = value.split("#");
        try {
            if (parts.length != 3) throw new NumberFormatException();
            return of(Long.parseLong(parts[0]), Long.parseLong(parts[1]), Long.parseLong(parts[2]));
        } catch (NumberFormatException ex) {
            throw ApiException.badRequest("INVALID_CONVERSATION_ID", "Expected listingId#userA#userB");
        }
    }

    public boolean hasParticipant(long userId) {
        return userA == userId || userB == userId;
    }

    public long otherThan(long userId) {
        return userA == userId ? userB : userA;
    }

    @Override
    public String toString() {
        return listingId + "#" + userA + "#" + userB;
    }
}
