package com.tasker.work;

import com.tasker.admin.AdminActions;
import com.tasker.exception.ApiException;
import com.tasker.job.JobAccess;
import com.tasker.job.JobAccess.Opened;
import com.tasker.job.JobMessages;
import com.tasker.job.JobPhotos;
import com.tasker.job.JobRules.Role;
import com.tasker.job.JobStep;
import com.tasker.job.JobViews;
import com.tasker.job.JobViews.View;
import com.tasker.model.Job;
import com.tasker.model.JobStatus;
import com.tasker.security.UserPrincipal;
import com.tasker.visit.CaseQueue;
import com.tasker.visit.CaseQueue.ForEvidence;
import com.tasker.visit.CaseQueue.Problem;
import com.tasker.visit.OpenVisits;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.util.UUID;

import static com.tasker.job.JobMessages.firstName;

/** Something is wrong with the work (docs/FLOWS.md, section 8). The money waits at once, both sides tell what happened, and an admin decides. */
@Service
@Transactional
public class Problems {

    private static final int MOST_PHOTOS = 5, MOST_TEXTS = 10;

    private final JobAccess access;
    private final JobViews views;
    private final JobPhotos photos;
    private final Changes changes;
    private final ReturnVisits returns;
    private final OpenVisits visits;
    private final CaseQueue cases;
    private final JobMessages messages;
    private final AdminActions actions;
    private final JdbcClient db;
    private final Clock clock;

    Problems(JobAccess access, JobViews views, JobPhotos photos, Changes changes, ReturnVisits returns, OpenVisits visits, CaseQueue cases, JobMessages messages,
             AdminActions actions, JdbcClient db, Clock clock) {
        this.access = access;
        this.views = views;
        this.photos = photos;
        this.changes = changes;
        this.returns = returns;
        this.visits = visits;
        this.cases = cases;
        this.messages = messages;
        this.actions = actions;
        this.db = db;
        this.clock = clock;
    }

    public View report(UUID jobId, UserPrincipal person, Problem kind, String reason) {
        check(kind, reason);
        Opened opened = access.lock(jobId, person);
        if (opened.role() == Role.ADMIN) {
            throw new AccessDeniedException("Admins report a problem elsewhere");
        }
        if (kind == Problem.UNSAFE) {
            if (opened.role() != Role.CLIENT) throw new AccessDeniedException("Only the client");
            unsafe(opened.job(), person.getId(), reason);
            return views.view(opened);
        }
        if (opened.role() == Role.CLIENT && opened.job().getStatus() == JobStatus.DISPUTED) {
            return views.view(opened); // the same tap again
        }
        open(access.check(opened, JobStep.REPORT_PROBLEM), kind, reason);
        return views.view(opened);
    }

    /** For example after a call. */
    public void reportByAdmin(UUID jobId, UserPrincipal admin, Problem given, String reason) {
        Problem kind = given == null ? Problem.OTHER : given;
        check(kind, reason);
        if (kind == Problem.UNSAFE) {
            Job job = access.lockForAdmin(jobId, admin.getId()).job();
            unsafe(job, job.getClient().getId(), reason);
        } else {
            open(access.lock(jobId, admin, JobStep.REPORT_PROBLEM), kind, reason);
        }
        actions.record(admin.getId(), kind == Problem.UNSAFE ? "SAFETY_REPORTED" : "PROBLEM_REPORTED", jobId, text(reason) == null ? kind.name() : reason);
    }

    private static void check(Problem kind, String reason) {
        if (kind == null) throw ApiException.invalid("kind", "Choose what went wrong.");
        if (kind == Problem.OTHER && text(reason) == null) throw ApiException.invalid("reason", "Write what happened.");
    }

    private static String text(String typed) {
        return typed == null || typed.isBlank() ? null : typed.strip();
    }

    /**
     * Nothing may show on the provider's phone, and no SMS goes to the client, because the provider may be standing there.
     * The job goes on as it was. The payout stops, and after 48 hours that looks like any other check.
     */
    private void unsafe(Job job, UUID clientId, String reason) {
        if (!JobViews.canSayUnsafe(job)) throw com.tasker.job.JobRules.notNow();
        if (cases.safety(job.getId(), job.getProvider().getId(), text(reason)).isPresent()) {
            for (String phone : db.sql("SELECT phone_number FROM users WHERE role = 'ADMIN' AND status = 'ACTIVE'").query(String.class).list()) {
                messages.sms(phone, "Zeidi: a safety report needs you now. Open To do in Zeidi.");
            }
        } else if (text(reason) != null) {
            save(cases.forEvidence(job.getId(), false).orElseThrow().caseId(), clientId, Role.CLIENT, text(reason), null);
        }
    }

    private void open(Opened opened, Problem kind, String reason) {
        Job job = opened.job();
        UUID id = job.getId();
        changes.close(id, "EXPIRED");
        returns.clear(id);
        visits.close(id);
        cases.dropAboutMoney(id);
        access.move(opened, JobStep.REPORT_PROBLEM, JobStatus.DISPUTED);
        int hours = cases.dispute(id, job.getProvider().getId(), kind, text(reason));
        String service = "the " + job.getService().getName() + " job";
        String tell = " Open Zeidi within " + hours + " hours to tell what happened and add photos. Then our team decides.";
        messages.sms(job.getProvider(), (opened.role() == Role.CLIENT ? firstName(job.getClient()) : "Our team") + " reported a problem with " + service
                + ", so the payment waits." + tell);
        messages.sms(job.getClient(), (opened.role() == Role.CLIENT ? "We got your report about " : "Our team looks at a problem with ") + service
                + ". The money stays with us." + tell);
    }

    /** One text or one photo at a time, so on weak data only the missing part is sent again. */
    public View tell(UUID jobId, UserPrincipal person, String text, byte[] photo) {
        Opened opened = access.lock(jobId, person);
        if (opened.role() != Role.CLIENT && opened.role() != Role.PROVIDER) {
            throw new AccessDeniedException("Only the two sides of the job");
        }
        ForEvidence open = cases.forEvidence(jobId, opened.role() == Role.PROVIDER).filter(it -> clock.instant().isBefore(it.until())).orElseThrow(() -> new ApiException(
                org.springframework.http.HttpStatus.CONFLICT, "TOO_LATE", "The time to add something is over. Our team decides with what is there."));
        boolean withPhoto = photo != null && photo.length > 0, withText = text != null && !text.isBlank();
        if (!withPhoto && !withText) {
            throw ApiException.invalid("text", "Write what happened, or add a photo.");
        }
        int before = db.sql("SELECT count(*) FROM case_evidence WHERE case_id = ? AND person_id = ? AND (photo_id IS NOT NULL) = ?")
                .params(open.caseId(), person.getId(), withPhoto).query(Integer.class).single();
        if (before >= (withPhoto ? MOST_PHOTOS : MOST_TEXTS)) {
            throw ApiException.invalid(withPhoto ? "file" : "text", withPhoto ? "You can add up to " + MOST_PHOTOS + " photos." : "You already told us a lot. Our team reads it all.");
        }
        UUID photoId = withPhoto ? photos.addFor(opened, "EVIDENCE", photo) : null;
        save(open.caseId(), person.getId(), opened.role(), text(text), photoId);
        return views.view(opened);
    }

    private void save(UUID caseId, UUID person, Role role, String text, UUID photoId) {
        db.sql("INSERT INTO case_evidence (case_id, person_id, role, text, photo_id, at) VALUES (:case, :person, :role, :text, :photo::uuid, :now)")
                .param("case", caseId).param("person", person).param("role", role.name()).param("text", text, java.sql.Types.VARCHAR).param("photo", photoId == null ? null : photoId.toString(), java.sql.Types.VARCHAR)
                .param("now", Timestamp.from(clock.instant())).update();
    }

    // ---- urgent help

    /** No money of this job moves until it is unfrozen. Everything else stays as it is. */
    public void freeze(UUID jobId, UserPrincipal admin, boolean freeze, String reason) {
        Job job = access.lockForAdmin(jobId, admin.getId()).job();
        if ((job.getFrozenAt() != null) == freeze) return;
        job.setFrozenAt(freeze ? clock.instant() : null);
        access.save(job);
        actions.record(admin.getId(), freeze ? "JOB_FROZEN" : "JOB_UNFROZEN", jobId, reason);
    }
}
