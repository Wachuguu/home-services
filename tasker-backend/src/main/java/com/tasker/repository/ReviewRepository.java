package com.tasker.repository;

import com.tasker.model.Review;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

/** Reviews in the database. Not used until reviews are built. */
@Repository
public interface ReviewRepository extends JpaRepository<Review, UUID> {
    List<Review> findByRevieweeIdOrderByCreatedAtDesc(UUID revieweeId);
    boolean existsByJobId(UUID jobId);
}
