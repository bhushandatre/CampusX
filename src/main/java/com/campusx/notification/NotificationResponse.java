package com.campusx.notification;

/** createdAt doubles as the notification id within the user's list (it is the DynamoDB sort key). */
public record NotificationResponse(String createdAt, NotificationType type, Long listingId, String text, boolean read) {
}
