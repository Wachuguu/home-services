package com.tasker.job;

import com.tasker.account.ServerKey;
import com.tasker.exception.ApiException;
import com.tasker.exception.ResourceNotFoundException;
import com.tasker.job.JobAccess.Opened;
import com.tasker.job.JobRules.Role;
import com.tasker.model.Job;
import com.tasker.model.JobStatus;
import com.tasker.security.UserPrincipal;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.util.List;
import java.util.UUID;

/** Photos a client adds to a request. Seen by the client, the provider being asked or chosen, and admins (FLOWS.md, section 11). */
@Service
@Transactional
public class JobPhotos {

    private static final int MOST = 5;

    private final JobAccess access;
    private final ServerKey key;
    private final JdbcClient db;
    private final Clock clock;

    JobPhotos(JobAccess access, ServerKey key, JdbcClient db, Clock clock) {
        this.access = access;
        this.key = key;
        this.db = db;
        this.clock = clock;
    }

    /** Also while a provider is looking, because they may ask for a clearer photo. */
    public UUID add(UUID jobId, UserPrincipal person, byte[] file) {
        Opened opened = access.lock(jobId, person, JobStep.CHOOSE_PROVIDER);
        if (ids(jobId).size() >= MOST) {
            throw ApiException.invalid("file", "You can add up to " + MOST + " photos. Remove one first.");
        }
        UUID photo = save(jobId, "REQUEST", file);
        access.save(opened.job());
        return photo;
    }

    /** Evidence for the admin when the provider's phone gave no location at the door (A-17). */
    public UUID addWorkArea(UUID jobId, UserPrincipal person, byte[] file) {
        Opened opened = access.lock(jobId, person);
        if (opened.role() != Role.PROVIDER) {
            throw new org.springframework.security.access.AccessDeniedException("Only the job's provider");
        }
        if (!needsWorkArea(opened.job())) {
            throw JobRules.notNow();
        }
        return save(jobId, "WORK_AREA", file);
    }

    /** A photo that belongs to a step of the work. The caller checked the step. */
    public UUID addFor(Opened opened, String kind, byte[] file) {
        return save(opened.job().getId(), kind, file);
    }

    boolean needsWorkArea(Job job) {
        return (job.getStatus() == JobStatus.IN_PROGRESS || job.getStatus() == JobStatus.INSPECTING)
                && db.sql("SELECT (SELECT count(*) FROM location_checks WHERE job_id = :job AND moment = 'ARRIVE' AND result = 'MISSING') > "
                        + "(SELECT count(*) FROM job_photos WHERE job_id = :job AND kind = 'WORK_AREA')").param("job", job.getId()).query(Boolean.class).single();
    }

    private UUID save(UUID jobId, String kind, byte[] file) {
        byte[] photo = CleanPhoto.from(file).orElseThrow(() -> ApiException.invalid("file", "We could not read this photo. Try another one (JPEG or PNG)."));
        return db.sql("INSERT INTO job_photos (job_id, kind, content, added_at) VALUES (?, ?, ?, ?) RETURNING id")
                .params(jobId, kind, key.encrypt(photo), Timestamp.from(clock.instant())).query(UUID.class).single();
    }

    public void remove(UUID jobId, UserPrincipal person, UUID photoId) {
        access.lock(jobId, person, JobStep.CHOOSE_PROVIDER);
        if (db.sql("DELETE FROM job_photos WHERE id = ? AND job_id = ?").params(photoId, jobId).update() == 0) {
            throw notFound(photoId);
        }
    }

    @Transactional(readOnly = true)
    public byte[] open(UUID jobId, UserPrincipal person, UUID photoId) {
        // The provider sees what the client sent about a problem, except about safety. The provider's own photos are only for our team.
        boolean notMine = person.getRole() != com.tasker.model.UserRole.ADMIN
                && db.sql("SELECT count(*) FROM case_evidence e JOIN cases c ON c.id = e.case_id WHERE e.photo_id = ? AND e.person_id <> ? "
                        + "AND NOT (? AND e.role = 'CLIENT' AND c.kind <> 'SAFETY')").params(photoId, person.getId(), person.getRole() == com.tasker.model.UserRole.PROVIDER).query(Integer.class).single() > 0;
        if (!mayLook(access.view(jobId, person)) || notMine) {
            throw notFound(photoId);
        }
        return key.decrypt(db.sql("SELECT content FROM job_photos WHERE id = ? AND job_id = ?").params(photoId, jobId)
                .query(byte[].class).optional().orElseThrow(() -> notFound(photoId)));
    }

    List<UUID> visibleTo(Opened opened) {
        return mayLook(opened) ? ids(opened.job().getId()) : List.of();
    }

    /** After a cancellation the provider has no more business with the client's home. */
    private static boolean mayLook(Opened opened) {
        return opened.role() != Role.PROVIDER || opened.job().getStatus() != JobStatus.CANCELLED;
    }

    private List<UUID> ids(UUID jobId) {
        return db.sql("SELECT id FROM job_photos WHERE job_id = ? AND kind = 'REQUEST' ORDER BY added_at, id").param(jobId).query(UUID.class).list();
    }

    private static ResourceNotFoundException notFound(UUID photoId) {
        return new ResourceNotFoundException("Photo", "id", photoId);
    }
}
