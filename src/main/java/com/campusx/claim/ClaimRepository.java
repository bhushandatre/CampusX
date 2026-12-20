package com.campusx.claim;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface ClaimRepository extends JpaRepository<Claim, Long> {

    boolean existsByListingId(Long listingId);

    @EntityGraph(attributePaths = {"listing", "listing.owner", "claimant"})
    Optional<Claim> findByListingId(Long listingId);
}
