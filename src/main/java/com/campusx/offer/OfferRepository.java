package com.campusx.offer;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface OfferRepository extends JpaRepository<Offer, Long> {

    @EntityGraph(attributePaths = {"listing", "listing.owner", "buyer"})
    Optional<Offer> findWithDetailsById(Long id);

    @EntityGraph(attributePaths = {"buyer"})
    List<Offer> findByListingIdOrderByCreatedAtDesc(Long listingId);

    @EntityGraph(attributePaths = {"buyer"})
    List<Offer> findByListingIdAndBuyerIdOrderByCreatedAtDesc(Long listingId, Long buyerId);

    List<Offer> findByListingIdAndStatusInAndIdNot(Long listingId, Collection<OfferStatus> statuses, Long id);

    @EntityGraph(attributePaths = {"listing"})
    List<Offer> findTop50ByBuyerIdOrderByCreatedAtDesc(Long buyerId);
}
