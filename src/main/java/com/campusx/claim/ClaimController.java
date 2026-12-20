package com.campusx.claim;

import com.campusx.auth.AuthUser;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "Claims")
public class ClaimController {

    private final ClaimService claimService;

    public ClaimController(ClaimService claimService) {
        this.claimService = claimService;
    }

    /** Claim a found item (LOST_FOUND) or reserve a sale item (SALE). Losers of a race get 409. */
    @PostMapping("/api/v1/listings/{id}/claim")
    @ResponseStatus(HttpStatus.CREATED)
    public ClaimResponse claim(@AuthenticationPrincipal AuthUser user, @PathVariable Long id) {
        return claimService.claim(user.id(), id);
    }

    @GetMapping("/api/v1/listings/{id}/claim")
    public ClaimResponse get(@AuthenticationPrincipal AuthUser user, @PathVariable Long id) {
        return claimService.get(user.id(), id);
    }
}
