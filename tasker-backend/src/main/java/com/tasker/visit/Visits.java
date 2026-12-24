package com.tasker.visit;

import com.tasker.admin.AdminActions;
import com.tasker.catalogue.Catalogue.PricingType;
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
import com.tasker.visit.OpenVisits.Visit;
import com.tasker.visit.Places.Location;
import com.tasker.visit.Places.Moment;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.util.UUID;

import static com.tasker.job.JobMessages.firstName;

/** From "I'm on my way" to the start code at the door (J8 and J9 in docs/FLOWS.md). Paying alone never starts a job. */
@Service
public class Visits {

    private final JobAccess access;
    private final JobViews views;
    private final OpenVisits visits;
    private final Places places;
    private final JobMessages messages;
    private final Settings settings;
    private final AdminActions actions;
    private final TransactionTemplate tx;
    private final Clock clock;

    Visits(JobAccess access, JobViews views, OpenVisits visits, Places places, JobMessages messages, Settings settings, AdminActions actions,
           TransactionTemplate tx, Clock clock) {
        this.access = access;
        this.views = views;
        this.visits = visits;
        this.places = places;
        this.messages = messages;
        this.settings = settings;
        this.actions = actions;
        this.tx = tx;
        this.clock = clock;
    }

    /** For the client only, until it is used. */
    public String code(UUID jobId, UserPrincipal person) {
        return tx.execute(t -> {
            Opened opened = access.view(jobId, person);
            if (opened.role() != Role.CLIENT) {
                throw new AccessDeniedException("Only the client may see the code");
            }
            return visits.of(jobId).map(visits::code).orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "NO_CODE",
                    opened.job().getStatus() == JobStatus.REQUESTED || opened.job().getStatus() == JobStatus.ACCEPTED
                            ? "You get your start code after the payment." : "This job does not need a start code any more."));
        });
    }

    public View setOff(UUID jobId, UserPrincipal person, Location location) {
        return tx.execute(t -> {
            Opened opened = access.lock(jobId, person);
            Job job = opened.job();
            if (opened.role() == Role.PROVIDER && job.getStatus() == JobStatus.ON_THE_WAY) {
                return views.view(opened); // the same tap again
            }
            access.check(opened, JobStep.SET_OFF);
            Visit visit = visits.of(jobId).orElseThrow(JobRules::notNow);
            if (visit.setOffAt() != null) {
                return views.view(opened); // the same tap again, on a return visit
            }
            int minutes = settings.get("set_off_before_minutes");
            if (clock.instant().isBefore(job.getStartsAt().minus(Duration.ofMinutes(minutes)))) {
                throw new ApiException(HttpStatus.CONFLICT, "TOO_EARLY", "You can set off from " + minutes + " minutes before the booked time.");
            }
            places.check(visit, Moment.SET_OFF, location);
            visits.setOff(visit);
            access.move(opened, JobStep.SET_OFF, job.getStatus() == JobStatus.RETURN_DUE ? JobStatus.RETURN_DUE : JobStatus.ON_THE_WAY);
            messages.sms(job.getClient(), firstName(job.getProvider()) + " is on the way. Your start code is in Zeidi. Give it only at your door.");
            return views.view(opened);
        });
    }

    /** A wrong code is counted and saved before it is refused, so asking many times at once does not give more tries. */
    public View arrive(UUID jobId, UserPrincipal person, String code, Location location, boolean withoutLocation) {
        record Answer(View view, int triesLeft) {}
        Answer answer = tx.execute(t -> {
            Opened opened = access.lock(jobId, person);
            if (opened.role() == Role.ADMIN) {
                throw new AccessDeniedException("Admins start a job with a reason, elsewhere");
            }
            if (opened.role() == Role.PROVIDER && (opened.job().getStatus() == JobStatus.IN_PROGRESS || opened.job().getStatus() == JobStatus.INSPECTING)) {
                return new Answer(views.view(opened), 0); // the same tap again
            }
            access.check(opened, JobStep.ARRIVE);
            Visit visit = visits.of(jobId).orElseThrow(JobRules::notNow);
            int most = settings.get("wrong_start_codes");
            if (visit.wrongTries() >= most) {
                return new Answer(null, 0);
            }
            if (!visits.code(visit).equals(code)) {
                visits.wrongTry(visit);
                return new Answer(null, most - visit.wrongTries() - 1);
            }
            Places.askOnce(location, withoutLocation);
            places.check(visit, Moment.ARRIVE, location);
            start(opened, visit);
            return new Answer(views.view(opened), 0);
        });
        if (answer.view() != null) {
            return answer.view();
        }
        if (answer.triesLeft() == 0) {
            throw new ApiException(HttpStatus.LOCKED, "CODE_LOCKED", "Too many wrong codes. Call our team, and we make a new code for the client.");
        }
        throw ApiException.invalid("code", "That code is not right. You have " + answer.triesLeft()
                + (answer.triesLeft() == 1 ? " try left." : " tries left.") + " Ask the client to read it again.");
    }

    private void start(Opened opened, Visit visit) {
        Job job = opened.job();
        visits.arrived(visit, opened.role() == Role.ADMIN);
        access.move(opened, JobStep.ARRIVE, job.getPricingType() == PricingType.QUOTE && job.getStatus() != JobStatus.RETURN_DUE ? JobStatus.INSPECTING : JobStatus.IN_PROGRESS);
        String name = firstName(job.getProvider());
        messages.sms(job.getClient(), name + " has arrived. If " + name + " is not with you, open Zeidi and tap Report a problem.");
    }

    // ---- admins

    /** For example when the client's phone is broken. The normal proof is missing, so such a job is never paid out by itself. */
    public void startByAdmin(UUID jobId, UserPrincipal admin, String reason) {
        tx.executeWithoutResult(t -> {
            Opened opened = access.lock(jobId, admin, JobStep.ARRIVE);
            start(opened, visits.of(jobId).orElseThrow(JobRules::notNow));
            actions.record(admin.getId(), "JOB_STARTED", jobId, reason);
        });
    }

    /** The old code stops working. The admin never sees the new one. */
    public void newCode(UUID jobId, UserPrincipal admin, String reason) {
        tx.executeWithoutResult(t -> {
            Opened opened = access.lock(jobId, admin);
            visits.newCode(visits.of(jobId).orElseThrow(JobRules::notNow));
            actions.record(admin.getId(), "NEW_START_CODE", jobId, reason);
            messages.sms(opened.job().getClient(), "Your new start code is " + visits.code(visits.of(jobId).orElseThrow())
                    + ". Give it only when " + firstName(opened.job().getProvider()) + " is at your door.");
        });
    }
}
