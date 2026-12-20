package com.campusx.claim;

import com.campusx.auth.AuthUser;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@Tag(name = "Claims")
public class ClaimController {

    private final ClaimService claimService;

    public ClaimController(ClaimService claimService) {
        this.claimService = claimService;
    }

    /**
     * SALE: reserve at once (first wins, others 409).
     * FOUND item: send a claim request with the answer to the finder's question; the finder decides.
     */
    @PostMapping("/api/v1/listings/{id}/claim")
    @ResponseStatus(HttpStatus.CREATED)
    public ClaimResponse claim(@AuthenticationPrincipal AuthUser user, @PathVariable Long id,
                               @Valid @RequestBody(required = false) ClaimRequest body) {
        return claimService.claim(user.id(), id, body == null ? null : body.answer());
    }

    /** Owner: the approved claim. Anyone else: their own request and its status. */
    @GetMapping("/api/v1/listings/{id}/claim")
    public ClaimResponse get(@AuthenticationPrincipal AuthUser user, @PathVariable Long id) {
        return claimService.get(user.id(), id);
    }

    /** Withdraw my pending claim request. */
    @DeleteMapping("/api/v1/listings/{id}/claim")
    public ClaimResponse withdraw(@AuthenticationPrincipal AuthUser user, @PathVariable Long id) {
        return claimService.withdraw(user.id(), id);
    }

    /** Owner only: every request with its answer, newest first. */
    @GetMapping("/api/v1/listings/{id}/claims")
    public List<ClaimResponse> list(@AuthenticationPrincipal AuthUser user, @PathVariable Long id) {
        return claimService.list(user.id(), id);
    }

    @PostMapping("/api/v1/listings/{id}/claims/{claimId}/approve")
    public ClaimResponse approve(@AuthenticationPrincipal AuthUser user, @PathVariable Long id,
                                 @PathVariable Long claimId) {
        return claimService.approve(user.id(), id, claimId);
    }

    @PostMapping("/api/v1/listings/{id}/claims/{claimId}/reject")
    public ClaimResponse reject(@AuthenticationPrincipal AuthUser user, @PathVariable Long id,
                                @PathVariable Long claimId) {
        return claimService.reject(user.id(), id, claimId);
    }
}
