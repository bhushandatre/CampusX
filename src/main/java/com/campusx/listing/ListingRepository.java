package com.campusx.listing;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * JpaSpecificationExecutor lets the service build a WHERE clause from optional filters at runtime.
 * @EntityGraph fetches owner and category in the same SELECT (a join), avoiding the N+1 problem
 * where mapping 20 listings would otherwise fire 40 extra queries.
 */
public interface ListingRepository extends JpaRepository<Listing, Long>, JpaSpecificationExecutor<Listing> {

    @Override
    @EntityGraph(attributePaths = {"owner", "category"})
    Page<Listing> findAll(Specification<Listing> spec, Pageable pageable);

    @EntityGraph(attributePaths = {"owner", "category"})
    Optional<Listing> findWithDetailsById(Long id);

    @EntityGraph(attributePaths = {"owner"})
    @Query("select l from Listing l where l.matchEmailAt is not null and l.matchEmailAt <= :now order by l.matchEmailAt")
    List<Listing> findDueReminders(@Param("now") java.time.Instant now, Pageable pageable);

    @Query("select l.id from Listing l where l.status = com.campusx.listing.ListingStatus.OPEN and l.createdAt < :cutoff")
    List<Long> findOpenCreatedBefore(@Param("cutoff") java.time.Instant cutoff, Pageable pageable);

    /** Matcher candidates; served by index (type, kind, status, created_at) from V2. */
    @EntityGraph(attributePaths = {"owner", "category"})
    List<Listing> findByTypeAndKindAndStatusAndCreatedAtAfterAndOwnerIdNot(
            ListingType type, LostFoundKind kind, ListingStatus status, Instant createdAfter, Long ownerId,
            Pageable pageable);
}
