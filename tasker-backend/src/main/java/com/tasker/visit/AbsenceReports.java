package com.tasker.visit;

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
import com.tasker.visit.CaseQueue.Kind;
import com.tasker.visit.OpenVisits.Visit;
import com.tasker.visit.Places.Location;
import com.tasker.visit.Places.Moment;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static com.tasker.job.JobMessages.firstName;

/**
 * "Client not available" (A-02): location check, SMS, a tap on "Call client" and a wait. Then the client can answer, and an admin decides.
 * The provider's screen promises no money.
 */
@Service
@Transactional
public class AbsenceReports {

    record Report(UUID visitId, Instant openedAt, Instant callTappedAt, Instant submittedAt, Instant answeredAt) {}

    private final JobAccess access;
    private final JobViews views;
    private final OpenVisits visits;
    private final Places places;
    private final CaseQueue cases;
    private final JobMessages messages;
    private final CallOut callOut;
    private final Settings settings;
    private final JdbcClient db;
    private final Clock clock;

    AbsenceReports(JobAccess access, JobViews views, OpenVisits visits, Places places, CaseQueue cases, JobMessages messages, CallOut callOut, Settings settings,
                   JdbcClient db, Clock clock) {
        this.access = access;
        this.views = views;
        this.visits = visits;
        this.places = places;
        this.cases = cases;
        this.messages = messages;
        this.callOut = callOut;
        this.settings = settings;
        this.db = db;
        this.clock = clock;
    }

    // ---- the provider at the door

    public View start(UUID jobId, UserPrincipal person, Location location, boolean withoutLocation) {
        Opened opened = open(jobId, person);
        Visit visit = visits.of(jobId).orElseThrow(JobRules::notNow);
        if (of(jobId).isPresent()) {
            return views.view(opened); // the same tap again
        }
        Job job = opened.job();
        if (clock.instant().isBefore(job.getStartsAt())) {
            throw new ApiException(HttpStatus.CONFLICT, "TOO_EARLY", "The booked time has not come yet. You can report this from the booked time.");
        }
        Places.askOnce(location, withoutLocation);
        places.check(visit, Moment.CLIENT_NOT_AVAILABLE, location);
        db.sql("INSERT INTO absence_reports (visit_id, opened_at) VALUES (?, ?)").params(visit.id(), now()).update();
        messages.sms(job.getClient(), firstName(job.getProvider()) + " is at the place and cannot find you. Please open the door or call. "
                + "Your start code is in Zeidi.");
        return views.view(opened);
    }

    public View callTapped(UUID jobId, UserPrincipal person) {
        Opened opened = open(jobId, person);
        Report report = of(jobId).orElseThrow(JobRules::notNow);
        db.sql("UPDATE absence_reports SET call_tapped_at = coalesce(call_tapped_at, ?) WHERE visit_id = ?").params(now(), report.visitId()).update();
        return views.view(opened);
    }

    public View submit(UUID jobId, UserPrincipal person) {
        Opened sent = access.lock(jobId, person);
        if (sent.role() == Role.PROVIDER && of(jobId).filter(r -> r.submittedAt() != null).isPresent()) {
            return views.view(sent); // the same tap again
        }
        Opened opened = open(jobId, person);
        Report report = of(jobId).orElseThrow(JobRules::notNow);
        if (report.callTappedAt() == null) {
            throw new ApiException(HttpStatus.CONFLICT, "CALL_FIRST", "Please call the client first, then report it.");
        }
        int minutes = settings.get("client_absent_wait_minutes");
        if (clock.instant().isBefore(report.openedAt().plus(Duration.ofMinutes(minutes)))) {
            throw new ApiException(HttpStatus.CONFLICT, "TOO_EARLY", "Please wait " + minutes + " minutes in all before you report it.");
        }
        int hours = settings.get("client_absent_answer_hours");
        if (opened.job().getStatus() == JobStatus.RETURN_DUE) {
            callOut.wait(opened, JobStep.CLIENT_NOT_AVAILABLE); // the labour goes back now, and the call-out fee waits for the decision
        }
        submit(opened.job(), report, clock.instant().plus(Duration.ofHours(hours)));
        messages.sms(opened.job().getClient(), firstName(opened.job().getProvider()) + " reported that nobody was there. Open Zeidi within "
                + hours + " hours to tell us what happened. Then our team decides.");
        return views.view(opened);
    }

    private Opened open(UUID jobId, UserPrincipal person) {
        Opened opened = access.lock(jobId, person, JobStep.CLIENT_NOT_AVAILABLE);
        // On a return visit "I'm on my way" does not change the status.
        if (opened.job().getStatus() == JobStatus.RETURN_DUE && visits.of(jobId).filter(visit -> visit.setOffAt() != null).isEmpty()) {
            throw JobRules.notNow();
        }
        return opened;
    }

    private void submit(Job job, Report report, Instant readyAt) {
        db.sql("UPDATE absence_reports SET submitted_at = coalesce(submitted_at, ?) WHERE visit_id = ?").params(now(), report.visitId()).update();
        cases.dropNobodyArrived(job.getId());
        cases.open(job.getId(), job.getProvider().getId(), job.getStatus() == JobStatus.AWAITING_CONFIRMATION ? Kind.RETURN_FAILED : Kind.CLIENT_ABSENT, null, readyAt);
    }

    // ---- the client

    /** Only the admin reads it. After the answer there is nothing to wait for. */
    public View answer(UUID jobId, UserPrincipal person, String text) {
        Opened opened = access.lock(jobId, person);
        if (opened.role() != Role.CLIENT) {
            throw new AccessDeniedException("Only the client answers");
        }
        Report report = of(jobId).filter(r -> r.submittedAt() != null).orElseThrow(JobRules::notNow);
        saveAnswer(opened.job(), report, text);
        return views.view(opened);
    }

    /** Both blame each other, so an admin decides at once. @return false when there is no report */
    boolean clientSaysNobodyCame(Opened opened) {
        Optional<Report> report = of(opened.job().getId());
        report.ifPresent(r -> saveAnswer(opened.job(), r, "The client says that the provider did not come."));
        return report.isPresent();
    }

    private void saveAnswer(Job job, Report report, String text) {
        // A second answer is added, so that nothing disappears.
        db.sql("UPDATE absence_reports SET answer = left(concat_ws(E'\\n', answer, ?), 1000), answered_at = ? WHERE visit_id = ?")
                .params(text, now(), report.visitId()).update();
        submit(job, report, clock.instant());
    }

    // ---- helpers

    /** The report of the open visit, or of the return visit that failed. */
    Optional<Report> of(UUID jobId) {
        return db.sql("SELECT r.visit_id, r.opened_at, r.call_tapped_at, r.submitted_at, r.answered_at FROM absence_reports r JOIN visits v ON v.id = r.visit_id JOIN jobs j ON j.id = v.job_id "
                + "WHERE v.job_id = ? AND v.arrived_at IS NULL AND (v.closed_at IS NULL OR j.status = 'AWAITING_CONFIRMATION')").param(jobId).query(Report.class).optional();
    }

    private Timestamp now() {
        return Timestamp.from(clock.instant());
    }
}
