package com.tasker.visit;

import com.tasker.admin.AdminActions;
import com.tasker.catalogue.Settings;
import com.tasker.exception.ApiException;
import com.tasker.exception.ResourceNotFoundException;
import com.tasker.job.Bookings;
import com.tasker.job.JobAccess;
import com.tasker.job.JobAccess.Opened;
import com.tasker.job.JobMessages;
import com.tasker.job.JobStep;
import com.tasker.model.Job;
import com.tasker.model.JobStatus;
import com.tasker.payment.Money;
import com.tasker.payment.Settlements;
import com.tasker.security.UserPrincipal;
import com.tasker.visit.CaseQueue.Kind;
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
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import static com.tasker.catalogue.Catalogue.thousands;
import static com.tasker.job.JobMessages.firstName;

/** What admins decide. They never type an amount: the server works out who gets what. A large amount needs a second admin, or 24 hours. */
@Service
@Transactional
public class Cases {

    public enum Outcome { AWARD, REFUND, REBOOK, CANCEL,
        /** Looked into. No money moves. */
        NOTED }

    public record CaseView(UUID id, UUID jobId, Kind kind, String service, String client, String provider, Integer amountKes, Instant startsAt,
                           Instant openedAt, Instant readyAt, Instant decideBy, List<LocationCheck> locationChecks,
                           Instant callTappedAt, String clientsAnswer, String note) {}
    public record LocationCheck(String moment, String result, Integer distanceM, Instant at) {}
    public record ApprovalView(UUID id, UUID jobId, UUID caseId, String outcome, int largestKes, String reason, UUID askedBy, Instant askedAt, Instant runsAt) {}

    private record Case(UUID id, UUID jobId, UUID providerId, Kind kind, Integer amountKes, String status, Instant readyAt) {}
    /** A decision that is possible now: the largest amount that moves, and how to do it. */
    private record Plan(int largest, Runnable run) {}

    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("EEE d MMM, HH:mm", Locale.ENGLISH).withZone(ZoneId.of("Africa/Nairobi"));
    private static final Duration WITHOUT_SECOND_ADMIN = Duration.ofHours(24);

    private final JobAccess access;
    private final Bookings bookings;
    private final Cancellations cancellations;
    private final OpenVisits visits;
    private final Settlements settlements;
    private final CallOut callOut;
    private final JobMessages messages;
    private final AdminActions actions;
    private final Settings settings;
    private final JdbcClient db;
    private final Clock clock;

    Cases(JobAccess access, Bookings bookings, Cancellations cancellations, OpenVisits visits, Settlements settlements, CallOut callOut, JobMessages messages, AdminActions actions,
          Settings settings, JdbcClient db, Clock clock) {
        this.access = access;
        this.bookings = bookings;
        this.cancellations = cancellations;
        this.visits = visits;
        this.settlements = settlements;
        this.callOut = callOut;
        this.messages = messages;
        this.actions = actions;
        this.settings = settings;
        this.db = db;
        this.clock = clock;
    }

    /** What waits, the most urgent first. */
    @Transactional(readOnly = true)
    public List<CaseView> open() {
        return db.sql("SELECT c.id, c.job_id, c.kind, s.name AS service, k.full_name AS client, p.full_name AS provider, c.amount_kes, j.starts_at, c.opened_at, "
                        + "c.ready_at, c.decide_by, r.call_tapped_at, r.answer, c.note FROM cases c LEFT JOIN LATERAL (SELECT a.* FROM absence_reports a JOIN visits v ON v.id = a.visit_id "
                        + "WHERE v.job_id = c.job_id AND v.provider_id = c.provider_id ORDER BY a.opened_at DESC LIMIT 1) r ON true JOIN jobs j ON j.id = c.job_id JOIN services s ON s.id = j.category_id "
                        + "JOIN users k ON k.id = j.client_id JOIN users p ON p.id = c.provider_id WHERE c.status = 'OPEN' ORDER BY c.decide_by, c.id LIMIT 200")
                .query((row, n) -> new CaseView(row.getObject("id", UUID.class), row.getObject("job_id", UUID.class), Kind.valueOf(row.getString("kind")),
                        row.getString("service"), row.getString("client"), row.getString("provider"), row.getObject("amount_kes", Integer.class),
                        row.getTimestamp("starts_at").toInstant(), row.getTimestamp("opened_at").toInstant(), row.getTimestamp("ready_at").toInstant(),
                        row.getTimestamp("decide_by").toInstant(), checks(row.getObject("job_id", UUID.class)),
                        row.getTimestamp("call_tapped_at") == null ? null : row.getTimestamp("call_tapped_at").toInstant(), row.getString("answer"), row.getString("note"))).list();
    }

    private List<LocationCheck> checks(UUID jobId) {
        return db.sql("SELECT moment, result, distance_m, at FROM location_checks WHERE job_id = ? ORDER BY id").param(jobId).query(LocationCheck.class).list();
    }

    @Transactional(readOnly = true)
    public List<ApprovalView> waitingApprovals() {
        return db.sql("SELECT id, job_id, case_id, outcome, largest_kes, reason, asked_by, asked_at, runs_at FROM approvals WHERE status = 'WAITING' ORDER BY runs_at")
                .query(ApprovalView.class).list();
    }

    // ---- deciding

    /** @return false when a second admin must agree first */
    public boolean decide(UUID caseId, UserPrincipal admin, Outcome outcome, Instant newTime, String reason) {
        if (outcome == Outcome.CANCEL) {
            throw notPossible();
        }
        return start(find(caseId).jobId(), caseId, admin.getId(), outcome, newTime, reason);
    }

    public boolean cancelJob(UUID jobId, UserPrincipal admin, String reason) {
        return start(jobId, null, admin.getId(), Outcome.CANCEL, null, reason);
    }

    private boolean start(UUID jobId, UUID caseId, UUID adminId, Outcome outcome, Instant newTime, String reason) {
        Plan plan = plan(jobId, caseId, adminId, outcome, newTime);
        actions.record(adminId, caseId == null ? "JOB_CANCELLED" : "CASE_" + outcome, jobId, reason);
        if (plan.largest() <= settings.get("second_admin_kes")) {
            plan.run().run();
            return true;
        }
        Instant runsAt = clock.instant().plus(WITHOUT_SECOND_ADMIN);
        int added = db.sql("INSERT INTO approvals (job_id, case_id, outcome, largest_kes, reason, asked_by, asked_at, runs_at, status) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'WAITING') ON CONFLICT DO NOTHING")
                .params(jobId, caseId, outcome.name(), plan.largest(), reason, adminId, Timestamp.from(clock.instant()), Timestamp.from(runsAt)).update();
        if (added == 0) {
            throw new ApiException(HttpStatus.CONFLICT, "ALREADY_WAITING", "A decision about this job already waits for a second admin.");
        }
        for (String phone : db.sql("SELECT phone_number FROM users WHERE role = 'ADMIN' AND status = 'ACTIVE'").query(String.class).list()) {
            messages.sms(phone, "Zeidi: an admin decided to move KES " + thousands(plan.largest()) + ". It happens in 24 hours, or when a second admin agrees. "
                    + "Refuse it in Zeidi if it is wrong.");
        }
        return false;
    }

    /** Never the same person. */
    public void approve(UUID approvalId, UserPrincipal admin, String reason) {
        ApprovalView approval = lockWaiting(approvalId);
        if (approval.askedBy().equals(admin.getId())) {
            throw new AccessDeniedException("The second admin must be someone else");
        }
        plan(approval.jobId(), approval.caseId(), approval.askedBy(), Outcome.valueOf(approval.outcome()), null).run().run();
        answer(approvalId, "DONE", admin.getId());
        actions.record(admin.getId(), "APPROVED", approval.jobId(), reason);
    }

    /** Also for the admin who asked, after a mistake. */
    public void refuse(UUID approvalId, UserPrincipal admin, String reason) {
        ApprovalView approval = lockWaiting(approvalId);
        answer(approvalId, "REFUSED", admin.getId());
        actions.record(admin.getId(), "REFUSED", approval.jobId(), reason);
    }

    void runWithoutSecondAdmin(UUID approvalId) {
        ApprovalView approval = lockWaiting(approvalId);
        plan(approval.jobId(), approval.caseId(), approval.askedBy(), Outcome.valueOf(approval.outcome()), null).run().run();
        answer(approvalId, "DONE", null);
    }

    void noLongerPossible(UUID approvalId) {
        lockWaiting(approvalId);
        answer(approvalId, "NOT_POSSIBLE", null);
    }

    /** Looks at the job as it is now, under its lock. Refuses what is not possible. */
    private Plan plan(UUID jobId, UUID caseId, UUID adminId, Outcome outcome, Instant newTime) {
        Opened opened = access.lockForAdmin(jobId, adminId);
        Job job = opened.job();
        if (caseId == null) {
            access.check(opened, JobStep.CANCEL);
            return Cancellations.isPaid(job) ? cancelAll(opened) : new Plan(0, () -> bookings.endUnpaid(opened));
        }
        Case found = find(caseId);
        if (!found.status().equals("OPEN")) {
            throw notPossible();
        }
        if (clock.instant().isBefore(found.readyAt())) {
            throw new ApiException(HttpStatus.CONFLICT, "WAITING_FOR_ANSWER", "The client can still answer. Decide after that, or when the answer is there.");
        }
        Plan plan = switch (found.kind()) {
            case CLIENT_ABSENT -> switch (outcome) {
                case AWARD -> award(opened);
                case REFUND -> cancelAll(opened);
                case REBOOK -> rebook(opened, newTime);
                case CANCEL, NOTED -> throw notPossible();
            };
            case LATE_FEE -> {
                if (outcome != Outcome.AWARD && outcome != Outcome.REFUND) throw notPossible();
                yield new Plan(found.amountKes(), () -> lateFee(job, found, outcome));
            }
            case NOBODY_ARRIVED -> {
                if (outcome != Outcome.REFUND) throw notPossible();
                yield cancelAll(opened);
            }
            case NO_QUOTE, RETURN_FAILED -> switch (outcome) {
                case AWARD -> callOutFee(opened);
                case REFUND -> noFee(opened);
                default -> throw notPossible();
            };
            case HELD_PAYOUT -> throw notPossible();
            case CASH_REQUEST, MANY_DECLINES, ODD_REQUEST, NOT_FINISHED -> {
                if (outcome != Outcome.NOTED) throw notPossible();
                yield new Plan(0, () -> {});
            }
        };
        return new Plan(plan.largest(), () -> {
            db.sql("UPDATE cases SET status = 'CLOSED', outcome = ?, closed_at = ? WHERE id = ?")
                    .params(outcome.name(), Timestamp.from(clock.instant()), caseId).update();
            plan.run().run();
        });
    }

    private Plan cancelAll(Opened opened) {
        Job job = opened.job();
        return new Plan(settlements.held(job.getId()), () -> {
            cancellations.end(opened, JobStep.CANCEL, 0, false);
            messages.sms(job.getProvider(), "Our team cancelled the " + job.getService().getName() + " job. Please do not go there.");
        });
    }

    /** The visit was made, so the provider gets the call-out fee. */
    private Plan callOutFee(Opened opened) {
        Job job = opened.job();
        return new Plan(job.getPriceKes(), () -> {
            callOut.keep(opened, JobStep.DECIDE);
            String fee = "the call-out fee of KES " + thousands(job.getPriceKes());
            messages.sms(job.getClient(), "Our team decided: " + firstName(job.getProvider()) + " gets " + fee + " for the " + job.getService().getName() + " visit.");
            messages.sms(job.getProvider(), "Our team decided: you get " + fee + ". The job has ended.");
        });
    }

    private Plan noFee(Opened opened) {
        Job job = opened.job();
        return new Plan(settlements.held(job.getId()), () -> {
            cancellations.end(opened, JobStep.DECIDE, 0, false);
            messages.sms(job.getProvider(), "Our team decided: the client gets the call-out fee back. The " + job.getService().getName() + " job has ended.");
        });
    }

    /** The same amounts as a late cancellation. */
    private Plan award(Opened opened) {
        Job job = opened.job();
        int held = settlements.held(job.getId());
        int fee = Money.lateCancelFee(job.getPricingType(), held, job.getLateCancelKes(), job.getLateCancelPercent());
        return new Plan(Math.max(fee, held - fee), () -> {
            cancellations.end(opened, JobStep.DECIDE, fee, false);
            messages.sms(job.getProvider(), "Our team decided: you get KES " + thousands(fee) + " for your trip. The job has ended.");
        });
    }

    /** Only when both agreed. The money stays, and the new visit has a new code. */
    private Plan rebook(Opened opened, Instant newTime) {
        if (newTime == null || !newTime.isAfter(clock.instant()) || newTime.isAfter(clock.instant().plus(Duration.ofDays(90)))) {
            throw ApiException.invalid("newTime", "Choose the new time that both agreed to.");
        }
        Job job = opened.job();
        return new Plan(0, () -> {
            visits.close(job.getId());
            job.setStartsAt(newTime);
            access.move(opened, JobStep.DECIDE, JobStatus.BOOKED);
            String code = visits.open(job.getId(), job.getProvider().getId()), when = WHEN.format(newTime);
            messages.sms(job.getClient(), firstName(job.getProvider()) + " now comes on " + when + ". Your new start code is " + code + ". Give it only at your door.");
            messages.sms(job.getProvider(), "The " + job.getService().getName() + " job is now on " + when + ".");
        });
    }

    private void lateFee(Job job, Case found, Outcome outcome) {
        String amount = "KES " + thousands(found.amountKes()), name = firstName(job.getProvider());
        if (outcome == Outcome.AWARD) {
            settlements.toProvider(job.getId(), found.providerId(), found.amountKes(), "LATE_FEE");
            messages.sms(job.getClient(), "Our team decided: " + amount + " goes to " + name + " for the trip.");
            messages.sms(job.getProvider(), "Our team decided: you get " + amount + " for your trip.");
        } else {
            settlements.refund(job.getId(), found.amountKes(), "CANCELLED");
            messages.sms(job.getClient(), "Our team decided: you also get the other " + amount + " back.");
            messages.sms(job.getProvider(), "Our team decided that there is no late cancellation fee for the cancelled " + job.getService().getName() + " job.");
        }
    }

    // ---- helpers

    private Case find(UUID id) {
        return db.sql("SELECT id, job_id, provider_id, kind, amount_kes, status, ready_at FROM cases WHERE id = ?").param(id).query(Case.class).optional()
                .orElseThrow(() -> new ResourceNotFoundException("Case", "id", id));
    }

    private ApprovalView lockWaiting(UUID id) {
        String status = db.sql("SELECT status FROM approvals WHERE id = ? FOR UPDATE").param(id).query(String.class).optional()
                .orElseThrow(() -> new ResourceNotFoundException("Approval", "id", id));
        if (!status.equals("WAITING")) throw notPossible();
        return db.sql("SELECT id, job_id, case_id, outcome, largest_kes, reason, asked_by, asked_at, runs_at FROM approvals WHERE id = ?").param(id)
                .query(ApprovalView.class).single();
    }

    private void answer(UUID id, String status, UUID admin) {
        db.sql("UPDATE approvals SET status = :status, answered_by = :admin::uuid WHERE id = :id")
                .param("status", status).param("admin", admin == null ? null : admin.toString(), java.sql.Types.VARCHAR).param("id", id).update();
    }

    private static ApiException notPossible() {
        return new ApiException(HttpStatus.CONFLICT, "NOT_POSSIBLE_NOW", "This is not possible, or it was already decided. Open the list again.");
    }
}
