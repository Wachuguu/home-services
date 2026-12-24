package com.tasker.work;

import com.tasker.catalogue.Settings;
import com.tasker.visit.CaseQueue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.util.UUID;
import java.util.function.Consumer;

/** Every minute: quotes and changes without an answer, visits without a quote, and returns that did not happen. */
@Component
public class WorkDeadlines {

    private static final Logger log = LoggerFactory.getLogger(WorkDeadlines.class);

    private final Confirming confirming;
    private final Changes changes;
    private final ReturnVisits returns;
    private final CaseQueue cases;
    private final Settings settings;
    private final JdbcClient db;
    private final TransactionTemplate tx;
    private final Clock clock;

    WorkDeadlines(Confirming confirming, Changes changes, ReturnVisits returns, CaseQueue cases, Settings settings, JdbcClient db, TransactionTemplate tx, Clock clock) {
        this.confirming = confirming;
        this.changes = changes;
        this.returns = returns;
        this.cases = cases;
        this.settings = settings;
        this.db = db;
        this.tx = tx;
        this.clock = clock;
    }

    @Scheduled(fixedDelay = 60_000, initialDelay = 80_000)
    public void run() {
        Timestamp now = Timestamp.from(clock.instant());
        each("SELECT job_id FROM changes WHERE status IN ('OPEN', 'APPROVED') AND answer_by <= ?", now, changes::timeIsUp);
        each("SELECT r.job_id FROM return_visits r JOIN jobs j ON j.id = r.job_id WHERE j.status = 'RETURN_DUE' AND r.latest_at <= ?", now, returns::timeIsUp);
        each("SELECT id FROM jobs j WHERE status = 'AWAITING_CONFIRMATION' AND frozen_at IS NULL AND confirm_by <= ? AND NOT EXISTS (SELECT 1 FROM cases WHERE job_id = j.id AND status = 'OPEN' "
                + "AND kind IN ('HELD_PAYOUT', 'RETURN_FAILED'))", now, confirming::timeIsUp);
        each("SELECT id FROM jobs WHERE status = 'AWAITING_CONFIRMATION' AND reminders_sent < 2 AND finished_at <= ?",
                Timestamp.from(clock.instant().minus(Duration.ofHours(settings.get("confirm_reminder_hours")))), confirming::remind);
        Timestamp dayAgo = Timestamp.from(clock.instant().minus(Duration.ofHours(settings.get("unfinished_queue_hours"))));
        String notFinished = "SELECT j.id FROM jobs j WHERE j.status = 'IN_PROGRESS' AND (SELECT max(at) FROM job_events WHERE job_id = j.id "
                + "AND to_status = 'IN_PROGRESS' AND from_status <> 'IN_PROGRESS') <= ? AND NOT EXISTS (SELECT 1 FROM cases WHERE job_id = j.id AND kind = 'NOT_FINISHED')";
        each(notFinished, dayAgo, job -> openCase(notFinished, dayAgo, job, CaseQueue.Kind.NOT_FINISHED));
        Timestamp noQuoteSince = Timestamp.from(clock.instant().minus(Duration.ofHours(settings.get("no_quote_queue_hours"))));
        String noQuote = "SELECT j.id FROM jobs j JOIN visits v ON v.job_id = j.id WHERE j.status = 'INSPECTING' AND v.arrived_at <= ? "
                + "AND NOT EXISTS (SELECT 1 FROM changes WHERE job_id = j.id) AND NOT EXISTS (SELECT 1 FROM cases WHERE job_id = j.id AND kind = 'NO_QUOTE' AND status = 'OPEN')";
        each(noQuote, noQuoteSince, job -> openCase(noQuote, noQuoteSince, job, CaseQueue.Kind.NO_QUOTE));
    }

    /** The job's lock first, and then look again: the quote or the finish may just have come. */
    private void openCase(String question, Timestamp time, UUID job, CaseQueue.Kind kind) {
        tx.executeWithoutResult(t -> {
            UUID provider = db.sql("SELECT provider_id FROM jobs WHERE id = ? FOR UPDATE").param(job).query(UUID.class).single();
            if (db.sql(question + " AND j.id = ?").params(time, job).query(UUID.class).optional().isPresent()) {
                cases.open(job, provider, kind, null, clock.instant(), null);
            }
        });
    }

    private void each(String question, Timestamp time, Consumer<UUID> work) {
        for (UUID job : db.sql(question).param(time).query(UUID.class).list()) {
            try {
                work.accept(job);
            } catch (RuntimeException e) {
                log.error("A deadline of job {} could not be handled. It is tried again in a minute.", job, e);
            }
        }
    }
}
