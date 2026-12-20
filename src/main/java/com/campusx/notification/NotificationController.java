package com.campusx.notification;

import com.campusx.auth.AuthUser;
import com.campusx.common.CursorPage;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/notifications")
@Tag(name = "Notifications")
public class NotificationController {

    private final NotificationService notificationService;

    public NotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @GetMapping
    public CursorPage<NotificationResponse> list(@AuthenticationPrincipal AuthUser user,
                                                 @RequestParam(required = false) String cursor,
                                                 @RequestParam(defaultValue = "20") @Min(1) @Max(50) int limit) {
        return notificationService.list(user.id(), cursor, limit);
    }

    @PostMapping("/{createdAt}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void markRead(@AuthenticationPrincipal AuthUser user, @PathVariable String createdAt) {
        notificationService.markRead(user.id(), createdAt);
    }
}
