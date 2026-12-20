package com.campusx.moderation;

import com.campusx.auth.AuthUser;
import com.campusx.moderation.ModerationDtos.ModerateRequest;
import com.campusx.moderation.ModerationDtos.ModerationCase;
import com.campusx.moderation.ModerationDtos.ReportRequest;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@Tag(name = "Moderation")
public class ModerationController {

    private final ModerationService moderationService;

    public ModerationController(ModerationService moderationService) {
        this.moderationService = moderationService;
    }

    @PostMapping("/api/v1/listings/{id}/report")
    @ResponseStatus(HttpStatus.CREATED)
    public void report(@AuthenticationPrincipal AuthUser user, @PathVariable Long id,
                       @Valid @RequestBody ReportRequest request) {
        moderationService.report(user.id(), id, request.reason(), request.details());
    }

    /** ADMIN only (SecurityConfig: /api/v1/admin/** hasRole ADMIN). */
    @GetMapping("/api/v1/admin/reports")
    public List<ModerationCase> openCases() {
        return moderationService.openCases();
    }

    @PostMapping("/api/v1/admin/listings/{id}/moderate")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void moderate(@AuthenticationPrincipal AuthUser user, @PathVariable Long id,
                         @Valid @RequestBody ModerateRequest request) {
        moderationService.moderate(user.id(), id, request.action(), request.note());
    }

    /** Who did what, newest first. Page with ?before={smallest id seen}. */
    @GetMapping("/api/v1/admin/audit")
    public List<AuditLog.Entry> audit(@RequestParam(required = false) Long before,
                                      @RequestParam(defaultValue = "50") int limit) {
        return moderationService.auditTrail(before, limit);
    }
}
