package com.tasker.visit;

import com.tasker.catalogue.Settings;
import com.tasker.exception.ApiException;
import com.tasker.job.Bookings;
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
import com.tasker.payment.Charges;
import com.tasker.payment.Money;
import com.tasker.payment.Settlements;
import com.tasker.security.UserPrincipal;
import com.tasker.work.Changes;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static com.tasker.catalogue.Catalogue.thousands;
import static com.tasker.job.JobMessages.firstName;

/** A paid visit that does not happen (J10 to J12 and J33 in docs/FLOWS.md). The money moves in the same change as the job. */
@Service
@Transactional
public class Cancellations {

    /** @param adminDecides only about the fee. The refund goes back at once */
    public record Cost(int refundKes, int feeKes, boolean adminDecides) {}

    private final JobAccess access;
    private final JobViews views;
    private final Bookings bookings;
    private final OpenVisits visits;
    private final AbsenceReports absences;
    private final CaseQueue cases;
    private final Charges charges;
    private final CallOut callOut;
    private final Changes changes;
    private final Settlements settlements;
    private final JobMessages messages;
    private final Settings settings;
    private final JdbcClient db;
    private final Clock clock;

    Cancellations(JobAccess access, JobViews views, Bookings bookings, OpenVisits visits, AbsenceReports absences, CaseQueue cases, Charges charges, CallOut callOut, Changes changes, Settlements settlements,
                  JobMessages messages, Settings settings, JdbcClient db, Clock clock) {
        this.access = access;
        this.views = views;
        this.bookings = bookings;
        this.visits = visits;
        this.absences = absences;
        this.cases = cases;
        this.charges = charges;
        this.callOut = callOut;
        this.changes = changes;
        this.settlements = settlements;
        this.messages = messages;
        this.settings = settings;
        this.db = db;
        this.clock = clock;
    }

    // ---- the client cancels

    @Transactional(readOnly = true)
    public Cost preview(UUID jobId, UserPrincipal person) {
        Opened opened = access.view(jobId, person);
        if (opened.role() != Role.CLIENT) {
            throw new AccessDeniedException("Only the client cancels");
        }
        access.check(opened, JobStep.CANCEL);
        refuseAfterTheCode(opened.job());
        return cost(opened.job());
    }

    /** @param shownRefund what the screen said. It is only compared, and never sets an amount */
    public View cancel(UUID jobId, UserPrincipal person, Integer shownRefund, boolean providerAskedMe) {
        Opened opened = access.lock(jobId, person);
        Job job = opened.job();
        if (opened.role() != Role.CLIENT || !isPaid(job) && job.getStatus() != JobStatus.IN_PROGRESS && job.getStatus() != JobStatus.RETURN_DUE) {
            return bookings.cancel(jobId, person);
        }
        access.check(opened, JobStep.CANCEL);
        refuseAfterTheCode(job);
        Cost cost = cost(job);
        String name = firstName(job.getProvider());
        if (shownRefund == null || shownRefund != cost.refundKes()) {
            throw new ApiException(HttpStatus.CONFLICT, "REFUND_CHANGED", (cost.feeKes() > 0 ? name + " has set off, so the refund changed. " : "")
                    + "If you cancel now, you get KES " + thousands(cost.refundKes()) + " back"
                    + (cost.feeKes() > 0 ? " and KES " + thousands(cost.feeKes()) + " is for the trip." : ".") + " Check it, then choose again.");
        }
        if (job.getStatus() == JobStatus.RETURN_DUE) {
            callOut.keep(opened, JobStep.CANCEL);
            messages.sms(job.getClient(), "Your " + job.getService().getName() + " job has ended. KES " + thousands(cost.refundKes()) + " goes back to the phone that paid. "
                    + name + " keeps the call-out fee of KES " + thousands(cost.feeKes()) + ".");
            messages.sms(job.getProvider(), firstName(job.getClient()) + " ended the " + job.getService().getName() + " job. Please do not go there. You get the call-out fee of KES "
                    + thousands(cost.feeKes()) + ".");
            return views.view(opened);
        }
        changes.close(job.getId(), "DECLINED");
        end(opened, JobStep.CANCEL, cost.feeKes(), cost.adminDecides() || providerAskedMe);
        messages.sms(job.getProvider(), firstName(job.getClient()) + " cancelled the " + job.getService().getName() + " job. Please do not go there."
                + (cost.feeKes() > 0 ? " Open Zeidi to see about the late cancellation fee." : ""));
        return views.view(opened);
    }

    private Cost cost(Job job) {
        int paid = settlements.held(job.getId());
        if (job.getStatus() == JobStatus.BOOKED) {
            return new Cost(paid, 0, false);
        }
        if (job.getStatus() == JobStatus.RETURN_DUE) {
            return new Cost(paid - job.getPriceKes(), job.getPriceKes(), false); // the labour goes back, the visit was made
        }
        int fee = Money.lateCancelFee(job.getPricingType(), paid, job.getLateCancelKes(), job.getLateCancelPercent());
        boolean certain = job.getStatus() == JobStatus.IN_PROGRESS || clock.instant().isBefore(job.getStartsAt())
                && db.sql("SELECT count(*) FROM visits v JOIN location_checks c ON c.visit_id = v.id AND c.moment = 'SET_OFF' AND c.result = 'OK' "
                + "WHERE v.job_id = ? AND v.closed_at IS NULL").param(job.getId()).query(Integer.class).single() > 0;
        return new Cost(paid - fee, fee, !certain);
    }

    /** Work that has started can only be cancelled as an answer to "Size is different", when it became bigger. */
    private void refuseAfterTheCode(Job job) {
        if (job.getStatus() == JobStatus.IN_PROGRESS && !changes.biggerSizeOpen(job.getId())) {
            throw JobRules.notNow();
        }
    }

    // ---- the provider does not come

    /** Full refund, and the client can choose someone else. */
    public View noShow(UUID jobId, UserPrincipal person) {
        Opened opened = access.lock(jobId, person);
        Job job = opened.job();
        if (opened.role() == Role.CLIENT && job.getStatus() == JobStatus.REQUESTED && "NO_SHOW".equals(lastStep(jobId))) {
            return views.view(opened); // the same tap again
        }
        access.check(opened, JobStep.NO_SHOW);
        int minutes = settings.get("no_show_after_minutes");
        if (clock.instant().isBefore(job.getStartsAt().plus(Duration.ofMinutes(minutes)))) {
            throw new ApiException(HttpStatus.CONFLICT, "TOO_EARLY", "You can report this from " + minutes + " minutes after the booked time. Try calling first.");
        }
        if (job.getStatus() == JobStatus.RETURN_DUE) {
            callOut.wait(opened, JobStep.NO_SHOW);
            cases.open(jobId, job.getProvider().getId(), CaseQueue.Kind.RETURN_FAILED, null, clock.instant());
            messages.sms(job.getClient(), "We are sorry that " + firstName(job.getProvider()) + " did not come back. The money for the labour goes back to the phone that paid. "
                    + "Our team decides about the call-out fee.");
            messages.sms(job.getProvider(), "The client told us that you did not come back, so the " + job.getService().getName() + " job has ended. Our team decides about the call-out fee.");
            return views.view(opened);
        }
        if (absences.clientSaysNobodyCame(opened)) {
            return views.view(opened); // the provider says that the client was not there, so an admin decides
        }
        var provider = job.getProvider();
        int back = bookings.release(opened, JobStep.NO_SHOW);
        messages.sms(job.getClient(), "We are sorry that " + firstName(provider) + " did not come. KES " + thousands(back)
                + " goes back to the phone that paid. Open Zeidi to choose someone else.");
        messages.sms(provider, "The client told us that you did not come, so the " + job.getService().getName() + " job is no longer yours. Call our team if this is wrong.");
        return views.view(opened);
    }

    private String lastStep(UUID jobId) {
        return db.sql("SELECT step FROM job_events WHERE job_id = ? ORDER BY id DESC LIMIT 1").param(jobId).query(String.class).optional().orElse("");
    }

    /** Nobody arrived. After some hours an admin sees it, and after a day the money goes back by itself (J33). */
    void nobodyArrived(UUID jobId) {
        Opened opened = access.lockForSystem(jobId);
        Job job = opened.job();
        if (!isPaid(job) || absences.of(jobId).filter(report -> report.submittedAt() != null).isPresent()) return;
        if (late(job, "nobody_arrived_refund_hours")) {
            end(opened, JobStep.TIME_IS_UP, 0, false);
            messages.sms(job.getProvider(), "The " + job.getService().getName() + " job was cancelled, because no start code was entered.");
        } else if (late(job, "nobody_arrived_queue_hours")) {
            cases.open(jobId, job.getProvider().getId(), CaseQueue.Kind.NOBODY_ARRIVED, null, clock.instant());
        }
    }

    private boolean late(Job job, String setting) {
        Instant from = job.getStartsAt().plus(Duration.ofHours(settings.get(setting)));
        return !clock.instant().isBefore(from);
    }

    // ---- the end of a paid job without work

    /** @param doubtful the fee waits for an admin. Everything else goes back now */
    void end(Opened opened, JobStep step, int fee, boolean doubtful) {
        Job job = opened.job();
        UUID provider = job.getProvider().getId();
        int refund = settlements.held(job.getId()) - fee;
        settlements.refund(job.getId(), refund, "CANCELLED");
        if (fee > 0 && doubtful) {
            cases.open(job.getId(), provider, CaseQueue.Kind.LATE_FEE, fee, clock.instant());
        } else if (fee > 0) {
            settlements.toProvider(job.getId(), provider, fee, "LATE_FEE");
        }
        visits.close(job.getId());
        charges.close(job.getId());
        access.move(opened, step, JobStatus.CANCELLED);
        messages.sms(job.getClient(), "Your " + job.getService().getName() + " job is cancelled."
                + (refund > 0 ? " KES " + thousands(refund) + " goes back to the phone that paid." : "")
                + (fee == 0 ? "" : doubtful ? " Our team decides about the other KES " + thousands(fee) + "."
                : " KES " + thousands(fee) + " goes to " + firstName(job.getProvider()) + " for the trip."));
    }

    static boolean isPaid(Job job) {
        return job.getStatus() == JobStatus.BOOKED || job.getStatus() == JobStatus.ON_THE_WAY;
    }
}
