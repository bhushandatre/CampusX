package com.campusx.messaging;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * recipientId is only needed when the listing owner replies (to say which buyer);
 * anyone else always messages the owner.
 */
public record SendMessageRequest(@NotBlank @Size(max = 2000) String body, Long recipientId) {
}
