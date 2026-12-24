package com.tasker.payment;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.util.UUID;

/**
 * Where every shilling is (PAY-07). Movements are only added, in the same transaction as the change they belong to.
 * The database refuses a movement that does not add up, is written twice, or gives out more than the job holds.
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class Ledger {

    /** Received = all the others together. */
    public record Balance(int received, int refundsWaiting, int refunded, int held, int providerDue, int commission, int providerPaid) {
        public Balance(int received, int refundsWaiting, int refunded, int held) { this(received, refundsWaiting, refunded, held, 0); }
        public Balance(int received, int refundsWaiting, int refunded, int held, int providerDue) { this(received, refundsWaiting, refunded, held, providerDue, 0, 0); }
    }

    private final JdbcClient db;
    private final Clock clock;

    public Ledger(JdbcClient db, Clock clock) {
        this.db = db;
        this.clock = clock;
    }

    public void received(UUID jobId, UUID paymentId, int amountKes) {
        move(jobId, "PAYMENT", paymentId, "HELD", "MPESA", amountKes);
    }

    /** The money still is with us, but it belongs to the client again. */
    public void refundDecided(UUID jobId, UUID refundId, int amountKes) {
        move(jobId, "REFUND_DECIDED", refundId, "REFUND_DUE", "HELD", amountKes);
    }

    /** The money still is with us, but it belongs to the provider. */
    public void payoutDecided(UUID jobId, UUID payoutId, int amountKes) {
        move(jobId, "PAYOUT_DECIDED", payoutId, "PROVIDER_DUE", "HELD", amountKes);
    }

    /** Our own part. A job is settled once. */
    public void commission(UUID jobId, int amountKes) {
        move(jobId, "COMMISSION", jobId, "COMMISSION", "HELD", amountKes);
    }

    /** Only after M-Pesa confirmed it. */
    public void payoutSent(UUID jobId, UUID payoutId, int amountKes) {
        move(jobId, "PAYOUT_SENT", payoutId, "MPESA", "PROVIDER_DUE", amountKes);
    }

    /** Only after M-Pesa confirmed it. */
    public void refundSent(UUID jobId, UUID refundId, int amountKes) {
        move(jobId, "REFUND_SENT", refundId, "MPESA", "REFUND_DUE", amountKes);
    }

    @Transactional(readOnly = true)
    public Balance of(UUID jobId) {
        return db.sql("SELECT coalesce(sum(amount_kes) FILTER (WHERE kind = 'PAYMENT' AND account = 'MPESA'), 0), "
                        + "-coalesce(sum(amount_kes) FILTER (WHERE account = 'REFUND_DUE'), 0), "
                        + "-coalesce(sum(amount_kes) FILTER (WHERE kind = 'REFUND_SENT' AND account = 'MPESA'), 0), "
                        + "-coalesce(sum(amount_kes) FILTER (WHERE account = 'HELD'), 0), "
                        + "-coalesce(sum(amount_kes) FILTER (WHERE account = 'PROVIDER_DUE'), 0), "
                        + "-coalesce(sum(amount_kes) FILTER (WHERE account = 'COMMISSION'), 0), "
                        + "-coalesce(sum(amount_kes) FILTER (WHERE kind = 'PAYOUT_SENT' AND account = 'MPESA'), 0) "
                        + "FROM ledger_tx t JOIN ledger_entries e ON e.tx_id = t.id WHERE t.job_id = ?").param(jobId)
                .query((row, n) -> new Balance(row.getInt(1), row.getInt(2), row.getInt(3), row.getInt(4), row.getInt(5),
                        row.getInt(6), row.getInt(7))).single();
    }

    private void move(UUID jobId, String kind, UUID sourceId, String minus, String plus, int amountKes) {
        long id = db.sql("INSERT INTO ledger_tx (job_id, kind, source_id, at) VALUES (?, ?, ?, ?) RETURNING id")
                .params(jobId, kind, sourceId, Timestamp.from(clock.instant())).query(Long.class).single();
        db.sql("INSERT INTO ledger_entries (tx_id, account, amount_kes) VALUES (:id, :plus, :kes), (:id, :minus, -:kes)")
                .param("id", id).param("plus", plus).param("minus", minus).param("kes", amountKes).update();
    }
}
