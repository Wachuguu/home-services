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

    public enum Kind { LATE_FEE, NOBODY_ARRIVED, CLIENT_ABSENT }

    private final Settings settings;
    private final JdbcClient db;
    private final Clock clock;

    CaseQueue(Settings settings, JdbcClient db, Clock clock) {
        this.settings = settings;
        this.db = db;
        this.clock = clock;
    }

    /** One open case of a kind per job. Opening it again can only make it ready sooner. @param readyAt before this, the other side may still answer */
    void open(UUID jobId, UUID providerId, Kind kind, Integer amountKes, Instant readyAt) {
        db.sql("INSERT INTO cases (job_id, provider_id, kind, amount_kes, status, opened_at, ready_at, decide_by) "
                        + "VALUES (:job, :provider, :kind, :kes, 'OPEN', :now, :ready, :by) ON CONFLICT (job_id, kind) WHERE status = 'OPEN' "
                        + "DO UPDATE SET ready_at = least(cases.ready_at, excluded.ready_at), decide_by = least(cases.decide_by, excluded.decide_by)")
                .param("job", jobId).param("provider", providerId).param("kind", kind.name()).param("kes", amountKes, java.sql.Types.INTEGER)
                .param("now", Timestamp.from(clock.instant())).param("ready", Timestamp.from(readyAt))
                .param("by", Timestamp.from(readyAt.plus(Duration.ofHours(settings.get("admin_decision_hours"))))).update();
    }

    /** The provider's report takes its place. */
    void dropNobodyArrived(UUID jobId) {
        db.sql("UPDATE cases SET status = 'CLOSED', closed_at = ? WHERE job_id = ? AND status = 'OPEN' AND kind = 'NOBODY_ARRIVED'")
                .params(Timestamp.from(clock.instant()), jobId).update();
    }

    /** It solved itself: nothing to decide any more. A late fee never does. */
    void drop(UUID jobId) {
        db.sql("UPDATE cases SET status = 'CLOSED', closed_at = ? WHERE job_id = ? AND status = 'OPEN' AND kind <> 'LATE_FEE'")
                .params(Timestamp.from(clock.instant()), jobId).update();
    }
}
