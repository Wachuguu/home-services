package com.tasker.job;

import com.tasker.exception.ApiException;
import com.tasker.exception.ResourceNotFoundException;
import com.tasker.job.JobRules.Role;
import com.tasker.model.Job;
import com.tasker.model.JobStatus;
import com.tasker.model.User;
import com.tasker.model.UserRole;
import com.tasker.repository.JobRepository;
import com.tasker.security.UserPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;

/**
 * The only door to a job. ArchitectureTest fails the build if other code loads a job by its ID.
 * A stranger gets the same answer as for a job that does not exist. Someone who has a part in the job,
 * but not this step, gets "not allowed". The right person at the wrong moment gets "not possible now".
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class JobAccess {

    /** A job, and this person's part in it. */
    public record Opened(Job job, Role role, UUID personId) {}

    /** After finishing nothing can be owed any more, so late money goes back and confirming need not wait. Everything else waits until M-Pesa's result is known (docs/FLOWS.md, "In flight"). */
    private static final Set<JobStep> DURING_A_PAYMENT = EnumSet.of(JobStep.PAY, JobStep.CONFIRM, JobStep.REPORT_PROBLEM, JobStep.REVIEW);

    /** These wait for a payment on its way, but not for long. Money that comes later goes back. */
    private static final Set<JobStep> WAITS_A_MOMENT = EnumSet.of(JobStep.FINISH, JobStep.ANSWER_CHANGE, JobStep.DECLINE_QUOTE);
    public static final Duration WAIT_FOR_PAYMENT = Duration.ofMinutes(3);

    private final JobRepository jobs;
    private final JdbcClient db;
    private final Clock clock;

    public JobAccess(JobRepository jobs, JdbcClient db, Clock clock) {
        this.jobs = jobs;
        this.db = db;
        this.clock = clock;
    }

    /** Only for looking. */
    public Opened view(UUID jobId, UserPrincipal person) {
        return opened(jobs.findById(jobId).orElseThrow(() -> notFound(jobId)), person);
    }

    /** Payments and refunds are not the provider's business: their earnings are elsewhere. */
    public Opened viewPayments(UUID jobId, UserPrincipal person) {
        Opened opened = view(jobId, person);
        if (opened.role() != Role.CLIENT && opened.role() != Role.ADMIN) {
            throw new AccessDeniedException("Not part of this role");
        }
        return opened;
    }

    /** Locks the job until the transaction ends. Check a step with {@link #check} before changing anything. */
    public Opened lock(UUID jobId, UserPrincipal person) {
        return opened(jobs.findAndLockById(jobId).orElseThrow(() -> notFound(jobId)), person);
    }

    /** Locks the job and refuses the step unless this person may take it now. */
    public Opened lock(UUID jobId, UserPrincipal person, JobStep step) {
        return check(lock(jobId, person), step);
    }

    public Opened check(Opened opened, JobStep step) {
        JobRules.check(opened.job().getStatus(), step, opened.role(), opened.job().getPricingType());
        if (!DURING_A_PAYMENT.contains(step) && (WAITS_A_MOMENT.contains(step) ? newPaymentOnItsWay(opened.job().getId()) : paymentOnItsWay(opened.job().getId()))) {
            throw new ApiException(HttpStatus.CONFLICT, "PAYMENT_CHECKING",
                    "A payment for this job is on its way. Wait until we know the result, then try again.");
        }
        return opened;
    }

    /** For an admin's decision, also when it happens later. The caller made sure that this is an admin. */
    public Opened lockForAdmin(UUID jobId, UUID adminId) {
        return new Opened(jobs.findAndLockById(jobId).orElseThrow(() -> notFound(jobId)), Role.ADMIN, adminId);
    }

    /** For deadlines and confirmed payments, where no person is asking. */
    public Opened lockForSystem(UUID jobId) {
        return new Opened(jobs.findAndLockById(jobId).orElseThrow(() -> notFound(jobId)), Role.SYSTEM, null);
    }

    /** The only place where a job's status changes. Every step is written in the history. */
    public void move(Opened opened, JobStep step, JobStatus to) {
        Job job = opened.job();
        JobStatus from = job.getStatus();
        if (!JobRules.next(from, step, opened.role(), job.getPricingType()).contains(to)) {
            throw JobRules.notNow();
        }
        job.setStatus(to);
        save(job);
        record(job.getId(), opened.role(), opened.personId(), step.name(), from, to);
    }

    /** A new job (J1). */
    public Job create(Job job, UUID clientId) {
        job.setStatus(JobStatus.REQUESTED);
        job.setCreatedAt(clock.instant());
        save(job);
        record(job.getId(), Role.CLIENT, clientId, "REQUEST", null, JobStatus.REQUESTED);
        return job;
    }

    /** Written at once, because the queries that follow read the database directly. */
    public void save(Job job) {
        job.setLastActivityAt(clock.instant());
        job.setUpdatedAt(clock.instant());
        jobs.saveAndFlush(job);
    }

    private void record(UUID jobId, Role role, UUID person, String step, JobStatus from, JobStatus to) {
        db.sql("INSERT INTO job_events (job_id, at, role, person_id, step, from_status, to_status) VALUES (?, ?, ?, ?, ?, ?, ?)")
                .params(jobId, Timestamp.from(clock.instant()), role.name(), person, step, from == null ? null : from.name(), to.name()).update();
    }

    private Opened opened(Job job, UserPrincipal person) {
        Role role = person.getRole() == UserRole.ADMIN ? Role.ADMIN
                : is(job.getClient(), person) ? Role.CLIENT
                : is(job.getProvider(), person) ? Role.PROVIDER
                : isAsked(job.getId(), person.getId()) ? Role.ASKED : null;
        if (role == null) {
            throw notFound(job.getId());
        }
        return new Opened(job, role, person.getId());
    }

    private boolean isAsked(UUID jobId, UUID personId) {
        return db.sql("SELECT count(*) FROM job_invitations WHERE job_id = ? AND provider_id = ? AND status = 'WAITING'")
                .params(jobId, personId).query(Integer.class).single() > 0;
    }

    /** Sent to M-Pesa, and the result is not known yet. */
    public boolean paymentOnItsWay(UUID jobId) {
        return db.sql("SELECT count(*) FROM payment_attempts WHERE job_id = ? AND status IN ('CREATED', 'PENDING', 'UNKNOWN', 'REVIEW')")
                .param(jobId).query(Integer.class).single() > 0;
    }

    /** Not older than the longest wait. */
    public boolean newPaymentOnItsWay(UUID jobId) {
        Instant since = clock.instant().minus(WAIT_FOR_PAYMENT);
        return db.sql("SELECT count(*) FROM payment_attempts WHERE job_id = ? AND status IN ('CREATED', 'PENDING', 'UNKNOWN', 'REVIEW') AND created_at > ?")
                .params(jobId, Timestamp.from(since)).query(Integer.class).single() > 0;
    }

    /** An admin stopped all money of this job (ADM-06). */
    public static ApiException frozen() {
        return new ApiException(HttpStatus.CONFLICT, "JOB_FROZEN", "Our team stopped the money of this job while they look at it. Try again later.");
    }

    /** What the server itself does after a confirmed payment or an agreement. */
    public static Opened asSystem(Opened opened) {
        return new Opened(opened.job(), Role.SYSTEM, null);
    }

    private static boolean is(User user, UserPrincipal person) {
        return user != null && user.getId().equals(person.getId());
    }

    private static ResourceNotFoundException notFound(UUID jobId) {
        return new ResourceNotFoundException("Job", "id", jobId);
    }
}
