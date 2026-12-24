package com.tasker.payment;

import com.tasker.admin.AdminActions;
import com.tasker.job.JobAccess;
import com.tasker.job.JobMessages;
import com.tasker.security.UserPrincipal;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.tasker.catalogue.Catalogue.thousands;

/** Money going back, always to the phone that paid. How it is sent is in {@link Transfers}. */
@Service
public class Refunds extends Transfers {

    /** What the client sees. DELAYED: our team looks after it, and the client has nothing to do. */
    public enum State { WAITING, SENT, DELAYED, DONE }
    public record RefundView(UUID id, State state, int amountKes, String phoneNumber, String receipt, Instant createdAt) {}
    public record AdminRefund(UUID id, UUID jobId, UUID paymentId, String client, String phoneNumber, int amountKes, String status, String reason,
                              int tries, String method, String problem, Instant createdAt, MpesaCodes.Advice advice) {}
    private record Row(UUID id, UUID jobId, UUID paymentId, String client, String phoneNumber, int amountKes, String status, String reason, int tries, String method,
                       String problem, Instant createdAt) {}

    private final JobAccess access;
    private final Ledger ledger;
    private final JobMessages messages;

    Refunds(JobAccess access, Ledger ledger, PaymentGateway gateway, Differences differences, JobMessages messages, AdminActions actions, JdbcClient db,
            TransactionTemplate tx, Clock clock) {
        super("Refund", gateway, differences, actions, db, tx, clock);
        this.access = access;
        this.ledger = ledger;
        this.messages = messages;
    }

    /** Part of the change that makes the refund necessary. Sending follows by itself. */
    void decide(UUID jobId, UUID paymentId, int amountKes, String reason) {
        UUID id = db.sql("INSERT INTO refunds (job_id, payment_id, amount_kes, reason, status, created_at) VALUES (?, ?, ?, ?, 'READY', ?) RETURNING id")
                .params(jobId, paymentId, amountKes, reason, now()).query(UUID.class).single();
        ledger.refundDecided(jobId, id, amountKes);
    }

    @Scheduled(fixedDelay = 5_000, initialDelay = 15_000)
    public void run() {
        sendAndAsk();
    }

    /** A reversal gives back exactly one whole payment, so it can never pay too much. */
    @Override
    Next next(UUID id) {
        return db.sql("SELECT r.job_id, r.amount_kes, p.phone, CASE WHEN p.amount_kes = r.amount_kes THEN p.receipt END AS reverses "
                + "FROM refunds r JOIN payment_attempts p ON p.id = r.payment_id WHERE r.id = ?").param(id).query(Next.class).single();
    }

    @Override
    void arrived(UUID id, UUID jobId, int amountKes, String phone, String receipt) {
        ledger.refundSent(jobId, id, amountKes);
        messages.sms(phone, "Your refund of KES " + thousands(amountKes) + " from Zeidi is on your M-Pesa.");
    }

    // ---- looking

    public List<RefundView> of(UUID jobId, UserPrincipal person) {
        return tx.execute(t -> {
            access.viewPayments(jobId, person);
            return db.sql("SELECT r.id, CASE r.status WHEN 'READY' THEN 'WAITING' WHEN 'SENT' THEN 'SENT' WHEN 'DONE' THEN 'DONE' ELSE 'DELAYED' END AS state, "
                            + "r.amount_kes, p.phone AS phone_number, (SELECT max(a.receipt) FROM refund_attempts a WHERE a.refund_id = r.id) AS receipt, r.created_at "
                            + "FROM refunds r JOIN payment_attempts p ON p.id = r.payment_id WHERE r.job_id = ? ORDER BY r.created_at DESC, r.id")
                    .param(jobId).query(RefundView.class).list();
        });
    }

    // ---- admins

    public List<AdminRefund> list(String status) {
        return db.sql("SELECT r.id, r.job_id, r.payment_id, u.full_name AS client, p.phone AS phone_number, r.amount_kes, r.status, r.reason, "
                        + "coalesce(a.number, 0) AS tries, a.method, a.problem, r.created_at FROM refunds r JOIN payment_attempts p ON p.id = r.payment_id "
                        + "JOIN users u ON u.id = p.client_id LEFT JOIN LATERAL (SELECT number, method, problem FROM refund_attempts "
                        + "WHERE refund_id = r.id ORDER BY number DESC LIMIT 1) a ON true "
                        + "WHERE (:status::text IS NULL OR r.status = :status) ORDER BY r.created_at DESC, r.id LIMIT 100")
                .param("status", status, java.sql.Types.VARCHAR).query(Row.class).list().stream().map(r -> new AdminRefund(r.id(), r.jobId(), r.paymentId(), r.client(), r.phoneNumber(), r.amountKes(),
                        r.status(), r.reason(), r.tries(), r.method(), r.problem(), r.createdAt(), r.status().equals("FAILED") ? advice(r.id()) : null)).toList();
    }
}
