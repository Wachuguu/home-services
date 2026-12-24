package com.tasker.work;

import com.tasker.catalogue.Settings;
import com.tasker.exception.ApiException;
import com.tasker.job.JobAccess;
import com.tasker.job.JobAccess.Opened;
import com.tasker.job.JobMessages;
import com.tasker.job.JobRules;
import com.tasker.job.JobRules.Role;
import com.tasker.job.JobStep;
import com.tasker.job.JobViews;
import com.tasker.job.JobViews.View;
import com.tasker.model.Job;
import com.tasker.model.JobStatus;
import com.tasker.security.UserPrincipal;
import com.tasker.visit.CallOut;
import com.tasker.visit.CaseQueue;
import com.tasker.visit.OpenVisits;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

import static com.tasker.catalogue.Catalogue.thousands;
import static com.tasker.job.JobMessages.firstName;

/** One return visit on a quote job, so that the client can buy parts (A-10). Both agree on the time, and the labour money stays held. */
@Service
@Transactional
public class ReturnVisits {

    /** The agreed time is the booked time of the job, so setting off, the door and a no-show work as on the first visit. */
    private record Return(Instant latestAt, boolean agreed, boolean moved, Instant proposedFor, String proposedBy) {}

    private static final Duration WITHIN = Duration.ofDays(3);
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("EEE d MMM, HH:mm", Locale.ENGLISH).withZone(ZoneId.of("Africa/Nairobi"));

    private final JobAccess access;
    private final JobViews views;
    private final OpenVisits visits;
    private final Changes changes;
    private final CallOut callOut;
    private final CaseQueue cases;
    private final JobMessages messages;
    private final Settings settings;
    private final JdbcClient db;
    private final Clock clock;

    ReturnVisits(JobAccess access, JobViews views, OpenVisits visits, Changes changes, CallOut callOut, CaseQueue cases, JobMessages messages,
                 Settings settings, JdbcClient db, Clock clock) {
        this.access = access;
        this.views = views;
        this.visits = visits;
        this.changes = changes;
        this.callOut = callOut;
        this.cases = cases;
        this.messages = messages;
        this.settings = settings;
        this.db = db;
        this.clock = clock;
    }

    /** The provider asks for the return. Later either side can ask for another time, once. */
    public View propose(UUID jobId, UserPrincipal person, Instant time) {
        Opened opened = access.lock(jobId, person, JobStep.PROPOSE_RETURN);
        Job job = opened.job();
        Return known = of(jobId).orElse(null);
        if (known != null && time.equals(known.proposedFor()) && opened.role().name().equals(known.proposedBy())) {
            return views.view(opened); // the same tap again
        }
        if (changes.isOpen(jobId)) {
            throw conflict("CHANGE_OPEN", "One thing at a time. Finish or take back the open change first.");
        }
        if (job.getStatus() == JobStatus.IN_PROGRESS && known != null && known.agreed()) {
            throw conflict("RETURN_USED", "There can be only one return visit on a job.");
        }
        if (job.getStatus() == JobStatus.RETURN_DUE && known.moved()) {
            throw conflict("MOVED_ONCE", "The date was already moved once. It cannot move again.");
        }
        refuseAfterSettingOff(jobId);
        Instant latest = known != null ? known.latestAt() : db.sql("SELECT paid_at FROM changes WHERE job_id = ? AND kind = 'LABOUR' AND status = 'PAID'").param(jobId)
                .query(Timestamp.class).single().toInstant().plus(WITHIN);
        if (!time.isAfter(clock.instant()) || time.isAfter(latest) || job.getStatus() == JobStatus.RETURN_DUE && time.equals(job.getStartsAt())) {
            throw ApiException.invalid("time", "Choose a new time before " + WHEN.format(latest) + ".");
        }
        db.sql("INSERT INTO return_visits (job_id, latest_at, proposed_for, proposed_by) VALUES (:job, :latest, :time, :by) "
                        + "ON CONFLICT (job_id) DO UPDATE SET proposed_for = :time, proposed_by = :by")
                .param("job", jobId).param("latest", Timestamp.from(latest)).param("time", Timestamp.from(time)).param("by", opened.role().name()).update();
        access.move(opened, JobStep.PROPOSE_RETURN, job.getStatus());
        boolean fromProvider = opened.role() == Role.PROVIDER;
        messages.sms(fromProvider ? job.getClient() : job.getProvider(), firstName(fromProvider ? job.getProvider() : job.getClient())
                + (job.getStatus() == JobStatus.IN_PROGRESS ? " wants to come back on " : " asks to move the return visit to ") + WHEN.format(time)
                + ". Open Zeidi to answer." + (fromProvider && job.getStatus() == JobStatus.IN_PROGRESS ? " We keep the money for the labour until the work is done." : ""));
        return views.view(opened);
    }

    /** @param shown the time on the screen, so that nobody agrees to a time that just changed */
    public View accept(UUID jobId, UserPrincipal person, Instant shown) {
        Opened opened = access.lock(jobId, person);
        if (opened.role() == Role.PROVIDER && opened.job().getStatus() == JobStatus.IN_PROGRESS) {
            throw JobRules.notNow(); // the client answers
        }
        access.check(opened, JobStep.AGREE_RETURN);
        Job job = opened.job();
        Return known = of(jobId).filter(r -> r.proposedFor() != null && !r.proposedBy().equals(opened.role().name())).orElseThrow(JobRules::notNow);
        if (!known.proposedFor().equals(shown)) {
            throw conflict("TIME_CHANGED", "The time is now " + WHEN.format(known.proposedFor()) + ". Check it and answer again.");
        }
        if (!shown.isAfter(clock.instant())) {
            throw conflict("TIME_PASSED", "This time has passed. Choose a new one.");
        }
        refuseAfterSettingOff(jobId);
        boolean first = job.getStatus() == JobStatus.IN_PROGRESS;
        db.sql("UPDATE return_visits SET agreed = true, moved = ?, proposed_for = NULL, proposed_by = NULL WHERE job_id = ?").params(!first, jobId).update();
        job.setStartsAt(shown);
        access.move(opened, JobStep.AGREE_RETURN, JobStatus.RETURN_DUE);
        String name = firstName(job.getProvider());
        if (first) {
            String code = visits.open(jobId, job.getProvider().getId());
            messages.sms(job.getClient(), name + " comes back on " + WHEN.format(shown) + ". Your new start code is " + code + ". Give it only at your door. The old code no longer works.");
        } else {
            messages.sms(job.getClient(), name + " now comes back on " + WHEN.format(shown) + ". Your start code stays the same.");
        }
        messages.sms(job.getProvider(), "The return visit to " + firstName(job.getClient()) + " is on " + WHEN.format(shown) + ". Ask for the new start code at the door.");
        return views.view(opened);
    }

    /** Says no to the other side, or takes back an own suggestion. Everything stays as it was. */
    public View decline(UUID jobId, UserPrincipal person) {
        Opened opened = access.lock(jobId, person);
        if (opened.role() != Role.CLIENT && opened.role() != Role.PROVIDER) {
            throw new AccessDeniedException("Only the two sides of the job");
        }
        Return known = of(jobId).filter(r -> r.proposedFor() != null).orElseThrow(JobRules::notNow);
        if (opened.job().getStatus() != JobStatus.IN_PROGRESS && opened.job().getStatus() != JobStatus.RETURN_DUE) {
            throw JobRules.notNow();
        }
        clear(jobId);
        Job job = opened.job();
        if (!known.proposedBy().equals(opened.role().name())) {
            boolean client = opened.role() == Role.CLIENT;
            messages.sms(client ? job.getProvider() : job.getClient(), firstName(client ? job.getClient() : job.getProvider()) + " cannot make " + WHEN.format(known.proposedFor())
                    + ". Call each other and suggest another time" + (job.getStatus() == JobStatus.RETURN_DUE ? ", or keep " + WHEN.format(job.getStartsAt()) : "") + ".");
        }
        return views.view(opened);
    }

    /** The client could not get the parts (J23). */
    public View noParts(UUID jobId, UserPrincipal person) {
        Opened opened = access.lock(jobId, person, JobStep.NO_PARTS);
        Job job = opened.job();
        callOut.keep(opened, JobStep.NO_PARTS);
        String fee = "KES " + thousands(job.getPriceKes());
        messages.sms(job.getClient(), "Your " + job.getService().getName() + " job has ended. The money for the labour goes back to the phone that paid. "
                + firstName(job.getProvider()) + " keeps the call-out fee of " + fee + ".");
        messages.sms(job.getProvider(), firstName(job.getClient()) + " has no parts, so please do not go there. You get the call-out fee of " + fee + ".");
        return views.view(opened);
    }

    /** Nobody came back in time (J24). A return that is agreed for the last moment gets the usual time to arrive. */
    void timeIsUp(UUID jobId) {
        Opened opened = access.lockForSystem(jobId);
        Job job = opened.job();
        Return known = of(jobId).orElseThrow();
        Instant arrived = job.getStartsAt().plus(Duration.ofHours(settings.get("nobody_arrived_queue_hours")));
        if (job.getStatus() != JobStatus.RETURN_DUE || clock.instant().isBefore(known.latestAt()) || clock.instant().isBefore(arrived)) return;
        clear(jobId);
        callOut.wait(opened, JobStep.TIME_IS_UP);
        cases.open(jobId, job.getProvider().getId(), CaseQueue.Kind.RETURN_FAILED, null, clock.instant());
        String text = "There was no return visit within 3 days, so the " + job.getService().getName() + " job has ended. Our team decides about the call-out fee.";
        messages.sms(job.getClient(), text + " The money for the labour goes back to the phone that paid.");
        messages.sms(job.getProvider(), text);
    }

    void clear(UUID jobId) {
        db.sql("UPDATE return_visits SET proposed_for = NULL, proposed_by = NULL WHERE job_id = ?").param(jobId).update();
    }

    private void refuseAfterSettingOff(UUID jobId) {
        if (visits.of(jobId).filter(visit -> visit.setOffAt() != null).isPresent()) {
            throw conflict("ON_THE_WAY", "The provider is already on the way, so the time cannot change.");
        }
    }

    private Optional<Return> of(UUID jobId) {
        return db.sql("SELECT latest_at, agreed, moved, proposed_for, proposed_by FROM return_visits WHERE job_id = ?").param(jobId).query(Return.class).optional();
    }

    private static ApiException conflict(String code, String message) {
        return new ApiException(HttpStatus.CONFLICT, code, message);
    }
}
