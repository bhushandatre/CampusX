package com.campusx.push;

import com.campusx.auth.AuthUser;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@Tag(name = "Push notifications")
public class PushController {

    /** Same shape as the browser's PushSubscription.toJSON(). */
    public record SubscribeRequest(@NotBlank @Size(max = 1000) String endpoint, @NotNull @Valid Keys keys) {
        public record Keys(@NotBlank @Size(max = 120) String p256dh, @NotBlank @Size(max = 40) String auth) {
        }
    }

    public record UnsubscribeRequest(@NotBlank @Size(max = 1000) String endpoint) {
    }

    private final PushService push;

    public PushController(PushService push) {
        this.push = push;
    }

    /** The public VAPID key the browser needs for pushManager.subscribe(applicationServerKey). */
    @GetMapping("/api/v1/push/config")
    public Map<String, Object> config(@AuthenticationPrincipal AuthUser user) {
        return Map.of("publicKey", push.publicKey(), "devices", push.countFor(user.id()));
    }

    @PostMapping("/api/v1/push/subscriptions")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void subscribe(@AuthenticationPrincipal AuthUser user, @Valid @RequestBody SubscribeRequest r) {
        push.subscribe(user.id(), r.endpoint(), r.keys().p256dh(), r.keys().auth());
    }

    @DeleteMapping("/api/v1/push/subscriptions")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unsubscribe(@AuthenticationPrincipal AuthUser user, @Valid @RequestBody UnsubscribeRequest r) {
        push.unsubscribe(user.id(), r.endpoint());
    }
}
