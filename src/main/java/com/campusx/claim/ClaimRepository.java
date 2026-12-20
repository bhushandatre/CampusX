package com.campusx.claim;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ClaimRepository extends JpaRepository<Claim, Long> {

    boolean existsByListingIdAndClaimantId(Long listingId, Long claimantId);

    @EntityGraph(attributePaths = {"listing", "listing.owner", "claimant"})
    Optional<Claim> findByListingIdAndStatus(Long listingId, ClaimStatus status);

    @EntityGraph(attributePaths = {"listing", "listing.owner", "claimant"})
    Optional<Claim> findByListingIdAndClaimantId(Long listingId, Long claimantId);

    @EntityGraph(attributePaths = {"listing", "listing.owner", "claimant"})
    Optional<Claim> findWithDetailsById(Long id);

    @EntityGraph(attributePaths = {"claimant"})
    List<Claim> findByListingIdOrderByCreatedAtDesc(Long listingId);

    List<Claim> findByListingIdAndStatusAndIdNot(Long listingId, ClaimStatus status, Long id);
}
