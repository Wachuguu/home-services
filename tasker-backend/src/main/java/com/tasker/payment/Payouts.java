package com.tasker.payment;

import com.tasker.admin.AdminActions;
import com.tasker.catalogue.Settings;
import com.tasker.job.JobMessages;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.tasker.catalogue.Catalogue.thousands;

/** Money to providers, once per job. {@link Settlements} decides the amount, and how it is sent is in {@link Transfers}. */
@Service
public class Payouts extends Transfers {

    public record AdminPayout(UUID id, UUID jobId, String provider, String phoneNumber, int amountKes, String status, String reason,
                              int tries, String receipt, String problem, Instant createdAt, MpesaCodes.Advice advice) {}
    private record Row(UUID id, UUID jobId, String provider, String phoneNumber, int amountKes, String status, String reason, int tries, String receipt, String problem,
                       Instant createdAt) {}

    private final Ledger ledger;
    private final JobMessages messages;
    private final Settings settings;

    Payouts(Ledger ledger, PaymentGateway gateway, Differences differences, JobMessages messages, Settings settings, AdminActions actions, JdbcClient db,
            TransactionTemplate tx, Clock clock) {
        super("Payout", gateway, differences, actions, db, tx, clock);
        this.ledger = ledger;
        this.messages = messages;
        this.settings = settings;
    }

    @Scheduled(fixedDelay = 5_000, initialDelay = 17_000)
    public void run() {
        sendAndAsk();
    }

    /**
     * After a new number, payouts wait, so the owner can notice when it was someone else (ACC-03). They also wait while an admin
     * checks a lost number, and while a safety report about the job is open.
     */
    @Override
    String mayBeSent() {
        return "NOT EXISTS (SELECT 1 FROM users u WHERE u.id = t.provider_id AND u.payout_phone_changed_at + make_interval(hours => "
                + settings.get("payout_number_hold_hours") + ") > '" + clock.instant() + "'::timestamptz) "
                + "AND NOT EXISTS (SELECT 1 FROM payout_number_checks n WHERE n.provider_id = t.provider_id AND n.status = 'PENDING') "
                + "AND NOT EXISTS (SELECT 1 FROM cases c WHERE c.job_id = t.job_id AND c.kind = 'SAFETY' AND c.status = 'OPEN')";
    }

    @Override
    Next next(UUID id) {
        return db.sql("SELECT p.job_id, p.amount_kes, coalesce(u.payout_phone, u.phone_number) AS phone, NULL AS reverses "
                + "FROM payouts p JOIN users u ON u.id = p.provider_id WHERE p.id = ?").param(id).query(Next.class).single();
    }

    @Override
    void arrived(UUID id, UUID jobId, int amountKes, String phone, String receipt) {
        ledger.payoutSent(jobId, id, amountKes);
        String service = db.sql("SELECT s.name FROM jobs j JOIN services s ON s.id = j.category_id WHERE j.id = ?").param(jobId).query(String.class).single();
        messages.sms(phone, "KES " + thousands(amountKes) + " for the " + service + " job is on your M-Pesa." + (receipt == null ? "" : " Receipt " + receipt + "."));
    }

    /** Only the provider can choose another number. */
    @Override
    void didNotArrive(UUID id, String code) {
        if (code == null || MpesaCodes.advice(code, null, null, null, clock).again() != MpesaCodes.Again.NEW_NUMBER) return;
        String phone = db.sql("SELECT u.phone_number FROM payouts p JOIN users u ON u.id = p.provider_id WHERE p.id = ?").param(id).query(String.class).single();
        messages.sms(phone, "M-Pesa cannot pay your earnings to the number you chose. Your money is safe. Please choose another number in Zeidi, under Me.");
    }

    public List<AdminPayout> list(String status) {
        return db.sql("SELECT p.id, p.job_id, u.full_name AS provider, coalesce(a.phone, u.payout_phone, u.phone_number) AS phone_number, p.amount_kes, p.status, p.reason, "
                        + "coalesce(a.number, 0) AS tries, a.receipt, a.problem, p.created_at FROM payouts p JOIN users u ON u.id = p.provider_id "
                        + "LEFT JOIN LATERAL (SELECT number, phone, receipt, problem FROM payout_attempts WHERE payout_id = p.id ORDER BY number DESC LIMIT 1) a ON true "
                        + "WHERE (:status::text IS NULL OR p.status = :status) ORDER BY p.created_at DESC, p.id LIMIT 100")
                .param("status", status, java.sql.Types.VARCHAR).query(Row.class).list().stream().map(r -> new AdminPayout(r.id(), r.jobId(), r.provider(), r.phoneNumber(),
                        r.amountKes(), r.status(), r.reason(), r.tries(), r.receipt(), r.problem(), r.createdAt(), r.status().equals("FAILED") ? advice(r.id()) : null)).toList();
    }
}
