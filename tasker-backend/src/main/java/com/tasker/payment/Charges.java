package com.tasker.payment;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** What the client owes. The server makes charges from the agreed price, so nobody can send their own amount. */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class Charges {

    /** @param payBy empty for the booking, which has its limit on the job */
    public record Charge(UUID id, int amountKes, Instant payBy) {}

    private final JdbcClient db;
    private final Clock clock;

    public Charges(JdbcClient db, Clock clock) {
        this.db = db;
        this.clock = clock;
    }

    /** The price, or on a quote job the call-out fee. */
    public void openBooking(UUID jobId, int amountKes) {
        db.sql("INSERT INTO charges (job_id, kind, amount_kes, status, created_at) VALUES (?, 'BOOKING', ?, 'OPEN', ?)")
                .params(jobId, amountKes, Timestamp.from(clock.instant())).update();
    }

    /** For something agreed during the job. */
    public UUID open(UUID jobId, String kind, int amountKes, Instant payBy) {
        return db.sql("INSERT INTO charges (job_id, kind, amount_kes, status, created_at, pay_by) VALUES (?, ?, ?, 'OPEN', ?, ?) RETURNING id")
                .params(jobId, kind, amountKes, Timestamp.from(clock.instant()), Timestamp.from(payBy)).query(UUID.class).single();
    }

    /** Nothing has to be paid any more. */
    public void close(UUID jobId) {
        db.sql("UPDATE charges SET status = 'CLOSED' WHERE job_id = ? AND status = 'OPEN'").param(jobId).update();
    }

    public Optional<Charge> open(UUID jobId) {
        return db.sql("SELECT id, amount_kes, pay_by FROM charges WHERE job_id = ? AND status = 'OPEN'").param(jobId).query(Charge.class).optional();
    }

    /** False when this charge is paid already or no longer needed. */
    public boolean paid(UUID chargeId) {
        return db.sql("UPDATE charges SET status = 'PAID' WHERE id = ? AND status = 'OPEN'").param(chargeId).update() == 1;
    }
}
