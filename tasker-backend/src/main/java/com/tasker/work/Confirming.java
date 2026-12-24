package com.tasker.work;

import com.tasker.catalogue.Settings;
import com.tasker.job.JobAccess;
import com.tasker.job.JobAccess.Opened;
import com.tasker.job.JobMessages;
import com.tasker.job.JobRules.Role;
import com.tasker.job.JobStep;
import com.tasker.job.JobViews;
import com.tasker.job.JobViews.View;
import com.tasker.model.Job;
import com.tasker.model.JobStatus;
import com.tasker.payment.Settlements;
import com.tasker.security.UserPrincipal;
import com.tasker.visit.CaseQueue;
import com.tasker.work.PayoutStops.Reason;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static com.tasker.catalogue.Catalogue.thousands;
import static com.tasker.job.JobMessages.firstName;

/** After "Finished": the client confirms, or stays silent until the time is up (docs/FLOWS.md, section 6). */
@Service
@Transactional
public class Confirming {

    private final JobAccess access;
    private final JobViews views;
    private final PayoutStops stops;
    private final Settlements settlements;
    private final CaseQueue cases;
    private final JobMessages messages;
    private final Settings settings;
    private final Clock clock;

    Confirming(JobAccess access, JobViews views, PayoutStops stops, Settlements settlements, CaseQueue cases, JobMessages messages, Settings settings, Clock clock) {
        this.access = access;
        this.views = views;
        this.stops = stops;
        this.settlements = settlements;
        this.cases = cases;
        this.messages = messages;
        this.settings = settings;
        this.clock = clock;
    }

    /** Also while an admin looks at the payout: the client's word is enough. */
    public View confirm(UUID jobId, UserPrincipal person) {
        Opened opened = access.lock(jobId, person);
        if (opened.role() == Role.CLIENT && opened.job().getStatus() == JobStatus.COMPLETED) {
            return views.view(opened); // the same tap again
        }
        access.check(opened, JobStep.CONFIRM);
        if (opened.job().getFrozenAt() != null) {
            throw JobAccess.frozen();
        }
        if (cases.hasSafety(jobId)) {
            throw new com.tasker.exception.ApiException(org.springframework.http.HttpStatus.CONFLICT, "WAITING_FOR_TEAM", "The payment is on hold. We'll call you first.");
        }
        pay(opened, JobStep.CONFIRM, firstName(opened.job().getClient()) + " confirmed the ");
        return views.view(opened);
    }

    private void pay(Opened opened, JobStep step, String why) {
        Job job = opened.job();
        int gets = settlements.settle(job, 0, job.isVisitOnly() ? "VISIT" : "WORK").provider();
        cases.dropAboutMoney(job.getId());
        access.move(opened, step, JobStatus.COMPLETED);
        messages.sms(job.getProvider(), why + job.getService().getName() + " job. KES " + thousands(gets) + " is on its way to your M-Pesa.");
    }

    /** 48 hours without an answer. */
    void timeIsUp(UUID jobId) {
        Opened opened = access.lockForSystem(jobId);
        Job job = opened.job();
        if (job.getStatus() != JobStatus.AWAITING_CONFIRMATION || job.getFrozenAt() != null || clock.instant().isBefore(job.getConfirmBy()) || cases.isAboutMoney(jobId)) {
            return; // it changed a moment ago, or an admin already has it
        }
        Set<Reason> reasons = stops.of(job);
        if (reasons.isEmpty()) {
            pay(opened, JobStep.TIME_IS_UP, "Nobody reported a problem with the ");
            return;
        }
        cases.hold(jobId, job.getProvider().getId(), reasons.stream().map(Reason::name).collect(Collectors.joining(",")));
        messages.sms(job.getProvider(), "Your payment for the " + job.getService().getName() + " job is under review. Our team decides within "
                + settings.get("admin_decision_hours") + " hours. Open Zeidi to see when.");
    }

    /** After an outage only one message goes out, not two. */
    void remind(UUID jobId) {
        Opened opened = access.lockForSystem(jobId);
        Job job = opened.job();
        if (job.getStatus() != JobStatus.AWAITING_CONFIRMATION || cases.isAboutMoney(jobId) || cases.hasSafety(jobId)) return;
        int due = remindersDue(job);
        if (due <= job.getRemindersSent()) return;
        job.setRemindersSent(due);
        access.save(job);
        String name = firstName(job.getProvider());
        messages.sms(job.getClient(), (job.isVisitOnly() ? "Did " + name + " visit you for the " + job.getService().getName() + " job?"
                : "Is the " + job.getService().getName() + " work by " + name + " fine?")
                + " Open Zeidi to confirm it or report a problem. Without an answer, " + name + " is paid when the time is up.");
    }

    private int remindersDue(Job job) {
        Duration waited = Duration.between(job.getFinishedAt(), clock.instant());
        return waited.compareTo(Duration.ofHours(settings.get("confirm_last_reminder_hours"))) >= 0 ? 2
                : waited.compareTo(Duration.ofHours(settings.get("confirm_reminder_hours"))) >= 0 ? 1 : 0;
    }
}
