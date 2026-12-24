package com.tasker.payment;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * Every night: do our records agree with each other, and with M-Pesa (PAY-07)? M-Pesa offers no list to compare with,
 * so we ask about each payment and transfer of the last two days once more.
 */
@Component
public class MoneyCheck {

    private static final Logger log = LoggerFactory.getLogger(MoneyCheck.class);
    private static final Duration LATELY = Duration.ofDays(2);

    /** Each line is written in two places: the money table, and the record that cannot be changed. */
    private static final String RECORDS = """
            WITH ours AS (
                SELECT 'PAYMENT' AS kind, id AS source_id, job_id, amount_kes FROM payment_attempts WHERE status = 'SUCCEEDED'
                UNION ALL SELECT 'REFUND_DECIDED', id, job_id, amount_kes FROM refunds
                UNION ALL SELECT 'REFUND_SENT', id, job_id, amount_kes FROM refunds WHERE status = 'DONE'
                UNION ALL SELECT 'PAYOUT_DECIDED', id, job_id, amount_kes FROM payouts
                UNION ALL SELECT 'PAYOUT_SENT', id, job_id, amount_kes FROM payouts WHERE status = 'DONE'),
            written AS (
                SELECT t.kind, t.source_id, t.job_id, max(e.amount_kes) AS amount_kes FROM ledger_tx t JOIN ledger_entries e ON e.tx_id = t.id
                WHERE t.kind <> 'COMMISSION' AND EXISTS (SELECT 1 FROM jobs WHERE id = t.job_id) GROUP BY t.id)
            SELECT coalesce(o.source_id, w.source_id) AS source_id, coalesce(o.job_id, w.job_id) AS job_id,
                   coalesce(o.kind, w.kind) || ': ' || coalesce(o.amount_kes::text, 'nothing') || ' and ' || coalesce(w.amount_kes::text, 'nothing') || ' written' AS text
            FROM ours o FULL JOIN written w ON w.kind = o.kind AND w.source_id = o.source_id WHERE o.amount_kes IS DISTINCT FROM w.amount_kes""";

    /** The job has ended and nobody decides about it any more, but the client's money is still here. */
    private static final String STILL_HELD = """
            SELECT j.id AS source_id, j.id AS job_id, 'The job has ended, but KES ' || h.kes || ' belongs to nobody' AS text
            FROM jobs j JOIN LATERAL (SELECT -coalesce(sum(e.amount_kes), 0) AS kes FROM ledger_tx t JOIN ledger_entries e ON e.tx_id = t.id
                WHERE t.job_id = j.id AND e.account = 'HELD') h ON true
            WHERE j.status IN ('COMPLETED', 'CANCELLED') AND h.kes <> 0 AND NOT EXISTS (SELECT 1 FROM cases WHERE job_id = j.id AND status = 'OPEN')""";

    private record Found(UUID sourceId, UUID jobId, String text) {}
    private record Payment(UUID id, UUID jobId, String checkoutId, String status) {}

    private final Differences differences;
    private final Refunds refunds;
    private final Payouts payouts;
    private final PaymentGateway gateway;
    private final JdbcClient db;
    private final Clock clock;

    MoneyCheck(Differences differences, Refunds refunds, Payouts payouts, PaymentGateway gateway, JdbcClient db, Clock clock) {
        this.differences = differences;
        this.refunds = refunds;
        this.payouts = payouts;
        this.gateway = gateway;
        this.db = db;
        this.clock = clock;
    }

    @Scheduled(cron = "0 0 2 * * *", zone = "Africa/Nairobi")
    public void run() {
        for (Found it : db.sql(RECORDS).query(Found.class).list()) differences.found("RECORDS", it.sourceId(), it.jobId(), it.text());
        for (Found it : db.sql(STILL_HELD).query(Found.class).list()) differences.found("STILL_HELD", it.sourceId(), it.jobId(), it.text());
        Instant since = clock.instant().minus(LATELY);
        for (Payment payment : db.sql("SELECT id, job_id, checkout_id, status FROM payment_attempts WHERE status IN ('SUCCEEDED', 'FAILED') "
                + "AND checkout_id IS NOT NULL AND created_at > ?").param(Timestamp.from(since)).query(Payment.class).list()) {
            try {
                compare(payment);
            } catch (RuntimeException e) {
                log.error("Payment {} could not be compared with M-Pesa", payment.id(), e);
            }
        }
        // The answers come later, as messages.
        refunds.askAgainAboutDoneSince(since);
        payouts.askAgainAboutDoneSince(since);
    }

    private void compare(Payment payment) {
        boolean ours = payment.status().equals("SUCCEEDED");
        String text = switch (gateway.checkPayment(payment.checkoutId())) {
            case PaymentCheck.Paid paid when !ours -> "We counted this payment as failed, and M-Pesa says it was paid";
            case PaymentCheck.Failed failed when ours -> "We counted this payment, and M-Pesa says it failed (code " + failed.code() + ")";
            default -> null;
        };
        if (text != null) differences.found("PAYMENT", payment.id(), payment.jobId(), text);
    }
}
