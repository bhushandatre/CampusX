package com.campusx.rating;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;

public final class RatingDtos {

    private RatingDtos() {
    }

    public record RateRequest(@NotNull @Min(1) @Max(5) Integer stars, @Size(max = 300) String comment) {
    }

    public record RatingItem(Long id, int stars, String comment, String raterName, Long listingId, String listingTitle,
                             Instant createdAt) {
        static RatingItem of(Rating r) {
            return new RatingItem(r.getId(), r.getStars(), r.getComment(), r.getRater().getName(),
                    r.getListing().getId(), r.getListing().getTitle(), r.getCreatedAt());
        }
    }

    /** Trust profile of a user: average stars, how many ratings, and the latest ones. */
    public record TrustProfile(Long userId, String name, Double average, int count, List<RatingItem> recent) {
    }
}
