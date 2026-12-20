package com.campusx.rating;

import com.campusx.auth.AuthUser;
import com.campusx.rating.RatingDtos.RateRequest;
import com.campusx.rating.RatingDtos.RatingItem;
import com.campusx.rating.RatingDtos.TrustProfile;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "Ratings")
public class RatingController {

    private final RatingService ratingService;

    public RatingController(RatingService ratingService) {
        this.ratingService = ratingService;
    }

    @PostMapping("/api/v1/listings/{id}/rating")
    @ResponseStatus(HttpStatus.CREATED)
    public RatingItem rate(@AuthenticationPrincipal AuthUser user, @PathVariable Long id,
                           @Valid @RequestBody RateRequest request) {
        return ratingService.rate(user.id(), id, request.stars(), request.comment());
    }

    @GetMapping("/api/v1/listings/{id}/rating")
    public RatingItem mine(@AuthenticationPrincipal AuthUser user, @PathVariable Long id) {
        return ratingService.mine(user.id(), id);
    }

    @GetMapping("/api/v1/users/{id}/ratings")
    public TrustProfile profile(@PathVariable Long id) {
        return ratingService.profile(id);
    }
}
