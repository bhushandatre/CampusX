package com.campusx.rating;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface RatingRepository extends JpaRepository<Rating, Long> {

    boolean existsByListingIdAndRaterId(Long listingId, Long raterId);

    Optional<Rating> findByListingIdAndRaterId(Long listingId, Long raterId);

    /** Served by idx_ratings_ratee_created. */
    @EntityGraph(attributePaths = {"rater", "listing"})
    List<Rating> findByRateeIdOrderByCreatedAtDesc(Long rateeId, Pageable page);
}
