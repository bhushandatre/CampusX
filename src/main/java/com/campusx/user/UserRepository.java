package com.campusx.user;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Spring Data generates the implementation at startup from the method names. */
public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByEmail(String email);

    boolean existsByEmail(String email);

    /**
     * Adds one rating in a single UPDATE (the database does the "+"), so two ratings arriving at once
     * cannot overwrite each other the way read-modify-write in Java could.
     */
    @Modifying(clearAutomatically = true)
    @Query("UPDATE User u SET u.ratingSum = u.ratingSum + :stars, u.ratingCount = u.ratingCount + 1 WHERE u.id = :id")
    void addRating(@Param("id") Long id, @Param("stars") int stars);
}
