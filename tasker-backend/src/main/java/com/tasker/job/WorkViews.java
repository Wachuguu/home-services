package com.tasker.job;

import com.tasker.catalogue.Catalogue.PricingType;
import com.tasker.catalogue.Settings;
import com.tasker.job.JobRules.Role;
import com.tasker.model.Job;
import com.tasker.model.JobStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/** What both sides see from the start code to the end: the paid time, a change or quote, a return visit, and finishing. */
@Component
public class WorkViews {

    /**
     * @param paidUntil hourly jobs: the end of the time that was paid
     * @param labourKes quote jobs: the whole paid labour price, with extras. The call-out fee is part of it
     * @param visitOnly only the call-out fee is left
     */
    public record Work(Instant startedAt, Instant paidUntil, Integer labourKes, Change change, ReturnVisit returnVisit, Finish finish, boolean visitOnly, Limits limits,
                       Payday payday) {}

    /**
     * While the finished work waits for the client's answer.
     * @param confirmBy   without an answer, the provider is paid then, unless something stops it
     * @param underReview it was stopped, and an admin decides
     * @param newProvider for the provider only: why it is checked. The other reasons are only for admins
     * @param willBeChecked for the client only: do not say that it pays automatically
     */
    public record Payday(Instant confirmBy, boolean underReview, Instant decideBy, boolean newProvider, boolean willBeChecked) {}

    /**
     * What the provider can fill in now, so that the app can say it before sending. The server checks it again.
     * @param sizeUntil     the last moment to say that a home is bigger
     * @param mostLabourKes for the quote, or later for extra labour
     * @param returnUntil   the last moment of a return visit
     * @param answerMinutes how long the client has to answer
     */
    public record Limits(int commissionPercent, Instant sizeUntil, Integer mostLabourKes, Integer mostHours, Instant returnUntil, int answerMinutes) {}

    /**
     * What waits for an answer or a payment.
     * @param dueKes        less than zero goes back to the client
     * @param priceAfterKes the whole price if both agree
     * @param youGetAfterKes for the provider only
     */
    public record Change(UUID id, String kind, boolean sentByMe, String size, Integer hours, Integer labourKes, int dueKes, int priceAfterKes,
                         Integer youGetAfterKes, String reason, UUID photoId, String status, Instant answerBy, boolean revised) {}

    /** @param latest the last moment for the return */
    public record ReturnVisit(Instant latest, boolean agreed, boolean moved, Instant proposedFor, boolean proposedByMe) {}

    /**
     * @param minutesLeft hourly jobs: paid time that was not used
     * @param early       enough time left to ask the client what they want
     */
    public record Finish(Instant finishedAt, int minutesLeft, boolean early, Instant moreWorkUntil, UUID photoId) {}

    private final Settings settings;
    private final JdbcClient db;
    private final Clock clock;

    private final PayoutForecast forecast;

    WorkViews(Settings settings, JdbcClient db, Clock clock, PayoutForecast forecast) {
        this.forecast = forecast;
        this.settings = settings;
        this.db = db;
        this.clock = clock;
    }

    Work of(Job job, Role role) {
        Instant started = startedAt(job.getId());
        if (started == null) {
            return null;
        }
        Instant paidUntil = paidUntil(job, started);
        return new Work(started, paidUntil, job.getLabourKes(), change(job, role), returnVisit(job, role), finish(job, paidUntil), job.isVisitOnly(),
                role == Role.PROVIDER && (job.getStatus() == JobStatus.INSPECTING || job.getStatus() == JobStatus.IN_PROGRESS) ? limits(job, started) : null,
                job.getStatus() == JobStatus.AWAITING_CONFIRMATION ? payday(job, role) : null);
    }

    private Payday payday(Job job, Role role) {
        return db.sql("SELECT decide_by, coalesce(reasons, '') AS reasons FROM cases WHERE job_id = ? AND status = 'OPEN' AND kind IN ('HELD_PAYOUT', 'RETURN_FAILED') LIMIT 1").param(job.getId())
                .query((row, n) -> new Payday(job.getConfirmBy(), true, instant(row.getTimestamp("decide_by")),
                        role != Role.CLIENT && row.getString("reasons").contains("NEW_PROVIDER"), role == Role.CLIENT))
                .optional().orElse(new Payday(job.getConfirmBy(), false, null, false, role == Role.CLIENT && forecast.willBeChecked(job)));
    }

    /** The work or the visit has ended, so the client's time to answer starts. */
    public void finished(Job job) {
        job.setFinishedAt(clock.instant());
        job.setConfirmBy(clock.instant().plus(Duration.ofHours(settings.get("payout_after_hours"))));
        job.setRemindersSent(0);
    }

    private Limits limits(Job job, Instant started) {
        boolean quote = job.getStatus() == JobStatus.INSPECTING;
        boolean labour = job.getPricingType() == PricingType.QUOTE;
        return new Limits(job.getCommissionPercent(),
                job.getPricingType() == PricingType.FIXED ? started.plus(Duration.ofMinutes(settings.get("size_change_minutes"))) : null,
                quote ? (Integer) settings.get("highest_labour_kes") : labour ? (Integer) mostExtraLabour(job.getId()) : null,
                job.getPricingType() == PricingType.HOURLY ? settings.get("longest_booking_hours") - job.getHours() : null,
                labour && !quote ? returnUntil(job.getId()) : null,
                settings.get(quote ? "quote_answer_minutes" : "change_pay_minutes"));
    }

    /** All extra labour together stays within a part of the first quote. */
    public int mostExtraLabour(UUID jobId) {
        int first = db.sql("SELECT labour_kes FROM changes WHERE job_id = ? AND kind = 'LABOUR' AND status = 'PAID'").param(jobId).query(Integer.class).single();
        int before = db.sql("SELECT coalesce(sum(labour_kes), 0)::int FROM changes WHERE job_id = ? AND kind = 'EXTRA_LABOUR' AND status = 'PAID'").param(jobId)
                .query(Integer.class).single();
        return Math.max(0, first * settings.get("extra_labour_percent") / 100 - before);
    }

    /** Three days after the labour was paid. */
    public Instant returnUntil(UUID jobId) {
        return db.sql("SELECT paid_at FROM changes WHERE job_id = ? AND kind = 'LABOUR' AND status = 'PAID'").param(jobId)
                .query(Timestamp.class).single().toInstant().plus(Duration.ofDays(3));
    }

    /** The first time a code was entered. Hours count from there. */
    public Instant startedAt(UUID jobId) {
        return db.sql("SELECT min(arrived_at) FROM visits WHERE job_id = ?").param(jobId).query((row, n) -> instant(row.getTimestamp(1))).list().getFirst();
    }

    public Instant paidUntil(Job job, Instant started) {
        return job.getPricingType() == PricingType.HOURLY && started != null ? started.plus(Duration.ofHours(job.getHours())) : null;
    }

    private Change change(Job job, Role role) {
        return db.sql("SELECT c.*, z.name AS size, EXISTS (SELECT 1 FROM changes o WHERE o.job_id = c.job_id AND o.status = 'REPLACED') AS revised "
                        + "FROM changes c LEFT JOIN service_sizes z ON z.id = c.size_id WHERE c.job_id = ? AND c.status IN ('OPEN', 'APPROVED')").param(job.getId())
                .query((row, n) -> {
                    int due = row.getInt("due_kes");
                    int before = job.getLabourKes() != null ? job.getLabourKes() : job.getPriceKes();
                    boolean withLabour = job.getPricingType() == PricingType.QUOTE;
                    return new Change(row.getObject("id", UUID.class), row.getString("kind"), row.getString("sent_by").equals(role.name()), row.getString("size"),
                            row.getObject("hours", Integer.class), row.getObject("labour_kes", Integer.class), due, before + due,
                            role == Role.PROVIDER ? afterCommission(before + due, withLabour && before + due <= job.getPriceKes() ? 0 : job.getCommissionPercent()) : null,
                            row.getString("reason"), row.getObject("photo_id", UUID.class), row.getString("status"), instant(row.getTimestamp("answer_by")), row.getBoolean("revised"));
                }).optional().orElse(null);
    }

    private ReturnVisit returnVisit(Job job, Role role) {
        return db.sql("SELECT latest_at, agreed, moved, proposed_for, proposed_by FROM return_visits WHERE job_id = ?").param(job.getId())
                .query((row, n) -> new ReturnVisit(instant(row.getTimestamp(1)), row.getBoolean(2), row.getBoolean(3), instant(row.getTimestamp(4)),
                        role.name().equals(row.getString(5)))).optional().orElse(null);
    }

    private Finish finish(Job job, Instant paidUntil) {
        if (job.getFinishedAt() == null || job.isVisitOnly()) {
            return null;
        }
        int left = paidUntil == null ? 0 : (int) Math.max(0, Duration.between(job.getFinishedAt(), paidUntil).toMinutes());
        Instant until = job.getFinishedAt().plus(Duration.ofMinutes(settings.get("more_work_minutes")));
        return new Finish(job.getFinishedAt(), left, left > settings.get("early_finish_minutes"),
                paidUntil == null ? null : until.isBefore(paidUntil) ? until : paidUntil,
                db.sql("SELECT id FROM job_photos WHERE job_id = ? AND kind = 'FINISH' ORDER BY added_at DESC LIMIT 1").param(job.getId()).query(UUID.class).optional().orElse(null));
    }

    /** Takes away the steps that the status alone would allow. The server checks each one again when it is taken. */
    Set<JobStep> possible(Set<JobStep> steps, Job job, Role role, JobViews.Visit visit, Work work) {
        Change change = work == null ? null : work.change();
        ReturnVisit back = work == null ? null : work.returnVisit();
        boolean open = change != null;
        boolean toAnswer = open && change.status().equals("OPEN") && !change.sentByMe();
        if (job.getStatus() == JobStatus.INSPECTING || job.getStatus() == JobStatus.IN_PROGRESS) {
            if (!open || !change.status().equals("APPROVED")) steps.remove(JobStep.PAY);
            if (!open) steps.remove(JobStep.DECLINE_QUOTE);
            // Before paying, the client can still change their mind.
            if (!toAnswer && !(open && role == Role.CLIENT && change.status().equals("APPROVED"))) steps.remove(JobStep.ANSWER_CHANGE);
            if (open) steps.remove(JobStep.SEND_CHANGE);
            if (open && (change.status().equals("APPROVED") || change.revised())) steps.remove(JobStep.SEND_QUOTE);
            if (open) steps.remove(JobStep.LEAVE_WITHOUT_QUOTE);
        }
        if (job.getStatus() == JobStatus.IN_PROGRESS) {
            if (!open || !change.kind().equals("SIZE") || change.dueKes() < 0) steps.remove(JobStep.CANCEL);
            if (open || back != null && back.agreed()) steps.remove(JobStep.PROPOSE_RETURN);
            if (!askedForMore(job.getId())) steps.remove(JobStep.REPORT_REQUEST);
        }
        if (job.getFrozenAt() != null || role == Role.CLIENT && db.sql("SELECT EXISTS (SELECT 1 FROM cases WHERE job_id = ? AND kind = 'SAFETY' AND status = 'OPEN')")
                .param(job.getId()).query(Boolean.class).single()) steps.remove(JobStep.CONFIRM);
        boolean setOff = visit != null && visit.setOffAt() != null;
        if (job.getStatus() == JobStatus.RETURN_DUE) {
            if (setOff) steps.remove(JobStep.SET_OFF);
            if (!setOff) steps.remove(JobStep.CLIENT_NOT_AVAILABLE);
            if (setOff || back.moved()) steps.remove(JobStep.PROPOSE_RETURN);
        }
        if (back == null || back.proposedFor() == null || back.proposedByMe()) steps.remove(JobStep.AGREE_RETURN);
        if (work == null || work.finish() == null || work.finish().moreWorkUntil() == null || !mayAskForMore(work.finish().finishedAt(), work.paidUntil())) {
            steps.remove(JobStep.MORE_WORK);
        }
        return steps;
    }

    public boolean mayAskForMore(Instant finishedAt, Instant paidUntil) {
        Instant now = clock.instant();
        return paidUntil != null && now.isBefore(paidUntil) && !now.isAfter(finishedAt.plus(Duration.ofMinutes(settings.get("more_work_minutes"))));
    }

    public boolean askedForMore(UUID jobId) {
        return db.sql("SELECT count(*) FROM job_events WHERE job_id = ? AND step = 'MORE_WORK'").param(jobId).query(Integer.class).single() > 0;
    }

    /** What the provider receives as the job stands now, or received. Empty on a quote job until the labour is paid. */
    Integer youGet(Job job) {
        if (job.getStatus() == JobStatus.COMPLETED) {
            return db.sql("SELECT amount_kes FROM payouts WHERE job_id = ?").param(job.getId()).query(Integer.class).optional().orElse(0);
        }
        if (job.isVisitOnly()) return job.getPriceKes();
        if (job.getPricingType() != PricingType.QUOTE) return afterCommission(job.getPriceKes(), job.getCommissionPercent());
        return job.getLabourKes() == null ? null : afterCommission(job.getLabourKes(), job.getLabourKes() <= job.getPriceKes() ? 0 : job.getCommissionPercent());
    }

    private static int afterCommission(int kes, int percent) {
        return kes - Math.toIntExact((long) kes * percent / 100);
    }

    private static Instant instant(Timestamp time) {
        return time == null ? null : time.toInstant();
    }
}
