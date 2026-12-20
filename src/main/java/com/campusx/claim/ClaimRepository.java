package com.campusx.claim;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ClaimRepository extends JpaRepository<Claim, Long> {

    boolean existsByListingId(Long listingId);
}
