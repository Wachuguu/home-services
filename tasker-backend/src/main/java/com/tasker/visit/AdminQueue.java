package com.tasker.visit;

import com.tasker.catalogue.Settings;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Everything that waits for an admin, the earliest deadline first (ADM-01). */
@Service
@Transactional(readOnly = true)
public class AdminQueue {

    /**
     * @param kind   a kind of case, or APPLICATION, PAYOUT_NUMBER, APPROVAL, PAYMENT, REFUND, PAYOUT, DIFFERENCE, SUSPENDED
     * @param group  MONEY, PEOPLE or JOBS
     * @param id     the case, approval, payment and so on. For an application and a suspended provider: the provider
     * @param name   the provider. For an approval: the admin who asked
     * @param detail what someone wrote, or what M-Pesa said
     */
    public record Item(String kind, String group, UUID id, UUID jobId, String service, String size, String name, Integer amountKes, String reasons, String detail,
                       Instant readyAt, Instant dueAt) {}

    private final Settings settings;
    private final JdbcClient db;

    AdminQueue(Settings settings, JdbcClient db) {
        this.settings = settings;
        this.db = db;
    }

    /** Safety reports first, then by deadline. What has no deadline of its own is due after the usual time for a decision. */
    public List<Item> all() {
        return db.sql("""
                SELECT q.kind, q.grp AS "group", q.id, q.job_id, s.name AS service, z.name AS size, coalesce(q.name, p.full_name) AS name, q.amount_kes, q.reasons, q.detail, q.ready_at,
                       coalesce(q.due_at, q.since + make_interval(hours => :hours)) AS due_at
                FROM (
                    SELECT c.kind, CASE WHEN c.kind IN ('HELD_PAYOUT', 'LATE_FEE', 'CASH_REQUEST') THEN 'MONEY' WHEN c.kind IN ('MANY_DECLINES', 'SAFETY') THEN 'PEOPLE' ELSE 'JOBS' END AS grp,
                           c.id, c.job_id, NULL::text AS name, CASE WHEN c.kind IN ('HELD_PAYOUT', 'DISPUTE', 'SAFETY') THEN
                               (SELECT -sum(e.amount_kes)::int FROM ledger_tx t JOIN ledger_entries e ON e.tx_id = t.id WHERE t.job_id = c.job_id AND e.account = 'HELD')
                               ELSE c.amount_kes END AS amount_kes,
                           c.reasons, c.note AS detail, c.ready_at, c.opened_at AS since, c.decide_by AS due_at
                    FROM cases c WHERE c.status = 'OPEN'
                    UNION ALL SELECT 'APPROVAL', 'MONEY', id, job_id, (SELECT full_name FROM users WHERE id = asked_by), largest_kes, NULL, reason, NULL, asked_at, runs_at FROM approvals WHERE status = 'WAITING'
                    UNION ALL SELECT 'PAYMENT', 'MONEY', id, job_id, NULL, amount_kes, NULL, problem, NULL, created_at, NULL FROM payment_attempts WHERE status = 'REVIEW'
                    UNION ALL SELECT 'REFUND', 'MONEY', r.id, r.job_id, NULL, r.amount_kes, r.status, (SELECT problem FROM refund_attempts WHERE refund_id = r.id ORDER BY number DESC LIMIT 1),
                        NULL, r.created_at, NULL FROM refunds r WHERE r.status IN ('UNKNOWN', 'FAILED')
                    UNION ALL SELECT 'PAYOUT', 'MONEY', o.id, o.job_id, NULL, o.amount_kes, o.status, (SELECT problem FROM payout_attempts WHERE payout_id = o.id ORDER BY number DESC LIMIT 1),
                        NULL, o.created_at, NULL FROM payouts o WHERE o.status IN ('UNKNOWN', 'FAILED')
                    UNION ALL SELECT 'DIFFERENCE', 'MONEY', id, job_id, NULL, NULL, NULL, text, NULL, found_at, NULL FROM differences WHERE closed_at IS NULL
                    UNION ALL SELECT 'APPLICATION', 'PEOPLE', a.provider_id, NULL, u.full_name, NULL, NULL, NULL, NULL, a.submitted_at, NULL
                        FROM provider_applications a JOIN users u ON u.id = a.provider_id WHERE a.status = 'PENDING'
                    UNION ALL SELECT 'PAYOUT_NUMBER', 'PEOPLE', n.id, NULL, u.full_name, NULL, NULL, NULL, NULL, n.asked_at, NULL
                        FROM payout_number_checks n JOIN users u ON u.id = n.provider_id WHERE n.status = 'PENDING'
                    UNION ALL SELECT 'SUSPENDED', 'JOBS', u.id, j.id, NULL, NULL, NULL, NULL, NULL,
                        coalesce((SELECT max(at) FROM admin_actions WHERE target_id = u.id AND action = 'SUSPEND_PROVIDER'), j.updated_at), NULL
                        FROM jobs j JOIN users u ON u.id = j.provider_id WHERE u.status = 'SUSPENDED' AND j.status NOT IN ('COMPLETED', 'CANCELLED')
                ) q LEFT JOIN jobs j ON j.id = q.job_id LEFT JOIN services s ON s.id = j.category_id LEFT JOIN service_sizes z ON z.id = j.size_id LEFT JOIN users p ON p.id = j.provider_id
                ORDER BY q.kind = 'SAFETY' DESC, due_at, q.id LIMIT 300""").param("hours", settings.get("admin_decision_hours")).query(Item.class).list();
    }
}
