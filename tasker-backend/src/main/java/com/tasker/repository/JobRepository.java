package com.tasker.repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.Optional;
import com.tasker.model.Job;
import com.tasker.model.JobStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface JobRepository extends JpaRepository<Job, UUID> {
    /** Only for JobAccess. The row stays locked until the transaction ends. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select j from Job j where j.id = :id")
    Optional<Job> findAndLockById(@Param("id") UUID id);

    List<Job> findByClientIdOrderByCreatedAtDesc(UUID clientId);
    List<Job> findByProviderIdOrderByCreatedAtDesc(UUID providerId);
    List<Job> findByStatus(JobStatus status);
    List<Job> findByClientIdAndStatus(UUID clientId, JobStatus status);
}
