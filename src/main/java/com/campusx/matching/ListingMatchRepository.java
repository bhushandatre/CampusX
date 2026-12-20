package com.campusx.matching;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface ListingMatchRepository extends JpaRepository<ListingMatch, Long> {

    boolean existsByLostListingIdAndFoundListingId(Long lostListingId, Long foundListingId);

    java.util.Optional<ListingMatch> findByLostListingIdAndFoundListingId(Long lostListingId, Long foundListingId);

    @Query("select m from ListingMatch m where m.lostListingId = :id or m.foundListingId = :id order by m.score desc")
    List<ListingMatch> findAllFor(Long id);
}
