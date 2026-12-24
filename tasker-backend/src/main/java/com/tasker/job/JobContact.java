package com.tasker.job;

import com.tasker.catalogue.Settings;
import com.tasker.exception.ApiException;
import com.tasker.job.JobAccess.Opened;
import com.tasker.job.JobRules.Role;
import com.tasker.model.Job;
import com.tasker.model.JobStatus;
import com.tasker.model.User;
import com.tasker.security.UserPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.util.UUID;

/** Phone numbers and the exact place, only for a paid job (docs/FLOWS.md, section 11). Each look is recorded. */
@Service
@Transactional
public class JobContact {

    /**
     * The other side of the job, and where the work is.
     * @param latitude empty when the client's phone gave no location
     * @param provider only for an admin, who sees both sides. Then the name and number above are the client's
     */
    public record Contact(String name, String phoneNumber, String estate, String landmark, Double latitude, Double longitude, Person provider) {}
    public record Person(String name, String phoneNumber) {}

    private final JobAccess access;
    private final Settings settings;
    private final JdbcClient db;
    private final Clock clock;

    JobContact(JobAccess access, Settings settings, JdbcClient db, Clock clock) {
        this.access = access;
        this.settings = settings;
        this.db = db;
        this.clock = clock;
    }

    public Contact open(UUID jobId, UserPrincipal person) {
        Opened opened = access.view(jobId, person);
        Job job = opened.job();
        Role role = opened.role();
        if (role == Role.ASKED) {
            throw new org.springframework.security.access.AccessDeniedException("Not part of this role");
        }
        if (role != Role.ADMIN && !isOpen(job)) {
            throw new ApiException(HttpStatus.CONFLICT, "CONTACT_CLOSED", job.getStatus() == JobStatus.REQUESTED || job.getStatus() == JobStatus.ACCEPTED
                    ? "You see each other's phone number after the payment." : "This job has ended, so phone numbers are no longer shown.");
        }
        db.sql("INSERT INTO contact_views (job_id, person_id, role, at) VALUES (?, ?, ?, ?)")
                .params(jobId, person.getId(), role.name(), Timestamp.from(clock.instant())).update();
        User other = role == Role.CLIENT ? job.getProvider() : job.getClient();
        return new Contact(other.getFullName(), other.getPhoneNumber(), job.getEstate(), job.getLandmark(),
                job.getLocation() == null ? null : job.getLocation().getY(), job.getLocation() == null ? null : job.getLocation().getX(),
                role != Role.ADMIN || job.getProvider() == null ? null : new Person(job.getProvider().getFullName(), job.getProvider().getPhoneNumber()));
    }

    private boolean isOpen(Job job) {
        return switch (job.getStatus()) {
            case REQUESTED, ACCEPTED, CANCELLED -> false;
            case BOOKED, ON_THE_WAY, INSPECTING, IN_PROGRESS, RETURN_DUE, AWAITING_CONFIRMATION, DISPUTED -> true;
            case COMPLETED -> db.sql("SELECT count(*) FROM job_events WHERE job_id = ? AND to_status = 'COMPLETED' AND at > ?")
                    .params(job.getId(), Timestamp.from(clock.instant().minus(Duration.ofDays(settings.get("contact_days")))))
                    .query(Integer.class).single() > 0;
        };
    }
}
