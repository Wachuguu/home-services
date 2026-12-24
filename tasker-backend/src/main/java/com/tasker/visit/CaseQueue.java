package com.tasker.visit;

import com.tasker.catalogue.Settings;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/** Puts things in the admin's queue and takes them out. Deciding is in {@link Cases}. */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class CaseQueue {

    public enum Kind { LATE_FEE, NOBODY_ARRIVED, CLIENT_ABSENT, NO_QUOTE, RETURN_FAILED,
        /** Only to look into. No money is decided. */
        CASH_REQUEST, MANY_DECLINES, ODD_REQUEST,
        /** Finished, but something stopped the automatic payout. */
        HELD_PAYOUT, NOT_FINISHED,
        /** The client or an admin reported a problem. */
        DISPUTE }

    private final Settings settings;
    private final JdbcClient db;
    private final Clock clock;

    CaseQueue(Settings settings, JdbcClient db, Clock clock) {
        this.settings = settings;
        this.db = db;
        this.clock = clock;
    }

    /** One open case of a kind per job. Opening it again can only make it ready sooner. @param readyAt before this, the other side may still answer */
    public void open(UUID jobId, UUID providerId, Kind kind, Integer amountKes, Instant readyAt) {
        open(jobId, providerId, kind, amountKes, readyAt, null);
    }

    /** @param note what the person wrote, for the admin */
    public void open(UUID jobId, UUID providerId, Kind kind, Integer amountKes, Instant readyAt, String note) {
        db.sql("INSERT INTO cases (job_id, provider_id, kind, amount_kes, status, opened_at, ready_at, decide_by, note) "
                        + "VALUES (:job, :provider, :kind, :kes, 'OPEN', :now, :ready, :by, :note) ON CONFLICT (job_id, kind) WHERE status = 'OPEN' "
                        + "DO UPDATE SET ready_at = least(cases.ready_at, excluded.ready_at), decide_by = least(cases.decide_by, excluded.decide_by)")
                .param("note", note, java.sql.Types.VARCHAR).param("job", jobId).param("provider", providerId).param("kind", kind.name()).param("kes", amountKes, java.sql.Types.INTEGER)
                .param("now", Timestamp.from(clock.instant())).param("ready", Timestamp.from(readyAt))
                .param("by", Timestamp.from(readyAt.plus(Duration.ofHours(settings.get("admin_decision_hours"))))).update();
    }

    /** @param reasons why the automatic payout stopped, for the admin */
    public void hold(UUID jobId, UUID providerId, String reasons) {
        open(jobId, providerId, Kind.HELD_PAYOUT, null, clock.instant());
        db.sql("UPDATE cases SET reasons = ? WHERE job_id = ? AND kind = 'HELD_PAYOUT' AND status = 'OPEN'").params(reasons, jobId).update();
    }

    /** Both sides tell what happened, and then an admin decides. @return how many hours they have */
    public int dispute(UUID jobId, UUID providerId, String reason) {
        open(jobId, providerId, Kind.DISPUTE, null, clock.instant(), reason);
        return askBoth(db.sql("SELECT id FROM cases WHERE job_id = ? AND kind = 'DISPUTE' AND status = 'OPEN'").param(jobId).query(UUID.class).single());
    }

    int askBoth(UUID caseId) {
        int hours = settings.get("evidence_hours");
        Instant until = clock.instant().plus(Duration.ofHours(hours));
        db.sql("UPDATE cases SET evidence_until = :until, ready_at = :until, decide_by = :by, warned_at = NULL WHERE id = :id").param("until", Timestamp.from(until))
                .param("by", Timestamp.from(until.plus(Duration.ofHours(settings.get("dispute_decision_hours"))))).param("id", caseId).update();
        return hours;
    }

    public record ForEvidence(UUID caseId, Instant until) {}

    public java.util.Optional<ForEvidence> forEvidence(UUID jobId) {
        return db.sql("SELECT id AS case_id, evidence_until AS until FROM cases WHERE job_id = ? AND status = 'OPEN' AND evidence_until IS NOT NULL").param(jobId)
                .query(ForEvidence.class).optional();
    }

    public void dropNotFinished(UUID jobId) {
        db.sql("UPDATE cases SET status = 'CLOSED', closed_at = ? WHERE job_id = ? AND status = 'OPEN' AND kind = 'NOT_FINISHED'")
                .params(Timestamp.from(clock.instant()), jobId).update();
    }

    /** An admin already decides who gets the money. */
    public boolean isAboutMoney(UUID jobId) {
        return db.sql("SELECT count(*) FROM cases WHERE job_id = ? AND status = 'OPEN' AND kind IN ('HELD_PAYOUT', 'RETURN_FAILED')").param(jobId)
                .query(Integer.class).single() > 0;
    }

    /** The money of this job is decided in another way. */
    public void dropAboutMoney(UUID jobId) {
        db.sql("UPDATE cases SET status = 'CLOSED', closed_at = ? WHERE job_id = ? AND status = 'OPEN' "
                + "AND kind IN ('HELD_PAYOUT', 'NOT_FINISHED', 'NO_QUOTE', 'RETURN_FAILED')").params(Timestamp.from(clock.instant()), jobId).update();
        db.sql("UPDATE approvals a SET status = 'NOT_POSSIBLE' FROM cases c WHERE a.job_id = ? AND a.status = 'WAITING' AND c.id = a.case_id AND c.status = 'CLOSED'").param(jobId).update();
    }

    /** The provider's report takes its place. */
    void dropNobodyArrived(UUID jobId) {
        db.sql("UPDATE cases SET status = 'CLOSED', closed_at = ? WHERE job_id = ? AND status = 'OPEN' AND kind = 'NOBODY_ARRIVED'")
                .params(Timestamp.from(clock.instant()), jobId).update();
    }

    public void dropNoQuote(UUID jobId) {
        db.sql("UPDATE cases SET status = 'CLOSED', closed_at = ? WHERE job_id = ? AND status = 'OPEN' AND kind = 'NO_QUOTE'")
                .params(Timestamp.from(clock.instant()), jobId).update();
    }

    /** Somebody arrived, or nobody will: whether someone was there does not matter any more. */
    void drop(UUID jobId) {
        db.sql("UPDATE cases SET status = 'CLOSED', closed_at = ? WHERE job_id = ? AND status = 'OPEN' AND kind IN ('NOBODY_ARRIVED', 'CLIENT_ABSENT')")
                .params(Timestamp.from(clock.instant()), jobId).update();
    }
}
