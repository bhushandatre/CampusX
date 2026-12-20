package com.campusx.matching;

import com.campusx.auth.AuthUser;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.Instant;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@Tag(name = "Matching")
public class MatchController {

    private final MatchingService matchingService;

    public MatchController(MatchingService matchingService) {
        this.matchingService = matchingService;
    }

    @GetMapping("/api/v1/listings/{id}/matches")
    public List<MatchResponse> matches(@AuthenticationPrincipal AuthUser user, @PathVariable Long id) {
        return matchingService.matchesFor(user.id(), id);
    }

    public record ReminderRequest(@Min(1) @Max(30) Integer days) {
    }

    public record ReminderResponse(Instant matchEmailAt) {
    }

    /** Owner of an open lost/found post: "email me a match update in N days". {"days": null} cancels. */
    @PutMapping("/api/v1/listings/{id}/match-reminder")
    public ReminderResponse setReminder(@AuthenticationPrincipal AuthUser user, @PathVariable Long id,
                                        @Valid @RequestBody ReminderRequest request) {
        return new ReminderResponse(matchingService.setReminder(user.id(), id, request.days()));
    }
}
