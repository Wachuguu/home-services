package com.tasker.payment;

import com.tasker.model.Job;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.util.List;
import java.util.UUID;

/** Decides where held money goes. Always part of the change that causes it, with the job locked. Sending follows by itself. */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class Settlements {

    private record Left(UUID id, int kes) {}

    private final Refunds refunds;
    private final Ledger ledger;
    private final JdbcClient db;
    private final Clock clock;

    Settlements(Refunds refunds, Ledger ledger, JdbcClient db, Clock clock) {
        this.refunds = refunds;
        this.ledger = ledger;
        this.db = db;
        this.clock = clock;
    }

    /** What the client paid for this job and nobody has yet. */
    public int held(UUID jobId) {
        return ledger.of(jobId).held();
    }

    /** Back to the phones that paid, newest payment first. */
    public void refund(UUID jobId, int amountKes, String reason) {
        int rest = amountKes;
        List<Left> payments = db.sql("SELECT p.id, (p.amount_kes - coalesce((SELECT sum(amount_kes) FROM refunds WHERE payment_id = p.id), 0))::int AS kes "
                + "FROM payment_attempts p WHERE p.job_id = ? AND p.applied ORDER BY p.created_at DESC, p.id").param(jobId).query(Left.class).list();
        for (Left payment : payments) {
            int part = Math.min(rest, payment.kes());
            if (part > 0) {
                refunds.decide(jobId, payment.id(), part, reason);
                rest -= part;
            }
        }
        if (rest != 0) {
            throw new IllegalStateException("Job " + jobId + ": KES " + rest + " to refund was never paid");
        }
    }

    /** The end of a job: the refund, our commission and the provider's part always add up to what was held (docs/FLOWS.md, section 10). */
    public Money.Split settle(Job job, int refundKes, String reason) {
        Money.Split split = split(job, refundKes);
        if (split.refund() > 0) refund(job.getId(), split.refund(), reason);
        if (split.commission() > 0) ledger.commission(job.getId(), split.commission());
        if (split.provider() > 0) toProvider(job.getId(), job.getProvider().getId(), split.provider(), reason);
        return split;
    }

    public Money.Split split(Job job, int refundKes) {
        return Money.split(job.getPricingType(), held(job.getId()), refundKes, job.getCommissionPercent(), job.getPriceKes());
    }

    public void toProvider(UUID jobId, UUID providerId, int amountKes, String reason) {
        UUID id = db.sql("INSERT INTO payouts (job_id, provider_id, amount_kes, reason, status, created_at) VALUES (?, ?, ?, ?, 'READY', ?) RETURNING id")
                .params(jobId, providerId, amountKes, reason, Timestamp.from(clock.instant())).query(UUID.class).single();
        ledger.payoutDecided(jobId, id, amountKes);
    }
}
