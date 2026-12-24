package com.tasker.job;

import com.tasker.exception.ResourceNotFoundException;
import com.tasker.job.JobAction.JobRole;
import com.tasker.model.Job;
import com.tasker.model.User;
import com.tasker.model.UserRole;
import com.tasker.repository.JobRepository;
import com.tasker.security.UserPrincipal;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * The only door to a job. ArchitectureTest fails the build if other code loads a job by its ID.
 * A stranger gets the same answer as for a job that does not exist. Someone who has a part in the job,
 * but not this action, gets "not allowed".
 */
@Component
public class JobAccess {

    private final JobRepository jobs;

    public JobAccess(JobRepository jobs) {
        this.jobs = jobs;
    }

    /** For actions that change the job, the row stays locked until the caller's transaction ends. */
    @Transactional(propagation = Propagation.MANDATORY)
    public Job open(UUID jobId, UserPrincipal person, JobAction action) {
        Job job = (action.changesJob() ? jobs.findAndLockById(jobId) : jobs.findById(jobId))
                .orElseThrow(() -> notFound(jobId));
        JobRole role = roleOf(person, job);
        if (role == null) {
            throw notFound(jobId);
        }
        if (!action.allows(role)) {
            throw new AccessDeniedException("Not part of this role");
        }
        return job;
    }

    private static JobRole roleOf(UserPrincipal person, Job job) {
        if (person.getRole() == UserRole.ADMIN) {
            return JobRole.ADMIN;
        }
        if (is(job.getClient(), person)) {
            return JobRole.CLIENT;
        }
        return is(job.getProvider(), person) ? JobRole.PROVIDER : null;
    }

    private static boolean is(User user, UserPrincipal person) {
        return user != null && user.getId().equals(person.getId());
    }

    private static ResourceNotFoundException notFound(UUID jobId) {
        return new ResourceNotFoundException("Job", "id", jobId);
    }
}
