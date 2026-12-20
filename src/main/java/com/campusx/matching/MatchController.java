package com.campusx.matching;

import com.campusx.auth.AuthUser;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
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
}
