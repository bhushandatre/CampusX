package com.campusx.media;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface ListingImageRepository extends JpaRepository<ListingImage, Long> {

    long countByListingId(Long listingId);

    List<ListingImage> findByListingIdOrderByPosition(Long listingId);

    /** Cover photos (position 0) for a whole page of listings in one query. */
    List<ListingImage> findByListingIdInAndPosition(Collection<Long> listingIds, int position);
}
