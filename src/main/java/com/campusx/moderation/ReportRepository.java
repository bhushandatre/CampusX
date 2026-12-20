package com.campusx.moderation;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ReportRepository extends JpaRepository<Report, Long> {

    boolean existsByListingIdAndReporterId(Long listingId, Long reporterId);

    long countByListingIdAndStatus(Long listingId, ReportStatus status);

    @EntityGraph(attributePaths = {"listing", "listing.owner", "reporter"})
    List<Report> findByStatusOrderByCreatedAtAsc(ReportStatus status);

    List<Report> findByListingIdAndStatus(Long listingId, ReportStatus status);
}
