package com.campusx.listing;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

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
}
