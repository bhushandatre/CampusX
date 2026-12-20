package com.campusx.media;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ListingImageRepository extends JpaRepository<ListingImage, Long> {

    long countByListingId(Long listingId);

    List<ListingImage> findByListingIdOrderByPosition(Long listingId);

    /** All photos of a page of listings in one query; the caller keeps the lowest position as the cover. */
    List<ListingImage> findByListingIdIn(Collection<Long> listingIds);

    Optional<ListingImage> findByListingIdAndPosition(Long listingId, int position);

    @Query("SELECT COALESCE(MAX(i.position), -1) FROM ListingImage i WHERE i.listingId = :listingId")
    int maxPosition(@Param("listingId") Long listingId);

    /** Hashed photos of these listings (for photo matching). */
    @Query("SELECT i FROM ListingImage i WHERE i.listingId IN :ids AND i.dhash IS NOT NULL")
    List<ListingImage> findHashed(@Param("ids") Collection<Long> ids);
}
