package com.campusx.events;

/**
 * "Send this email". Goes through the outbox and Kafka like every other event, so an email is only sent
 * if the change that caused it committed (e.g. the verification token really exists), and a broken mail
 * server means retries and a dead-letter topic instead of a failed HTTP request.
 */
public record EmailRequestedEvent(String eventId, String to, String subject, String body) {
}
