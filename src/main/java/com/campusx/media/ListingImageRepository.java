package com.campusx.media;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ListingImageRepository extends JpaRepository<ListingImage, Long> {

    long countByListingId(Long listingId);

    List<ListingImage> findByListingIdOrderByPosition(Long listingId);
}
