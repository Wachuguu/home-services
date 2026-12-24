package com.tasker.visit;

import com.tasker.exception.ResourceNotFoundException;
import com.tasker.job.JobAccess;
import com.tasker.job.JobViews;
import com.tasker.job.JobViews.View;
import com.tasker.model.Job;
import com.tasker.payment.Ledger;
import com.tasker.security.UserPrincipal;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** What an admin needs to see before deciding. Only looking: nothing changes here. */
@Service
@Transactional(readOnly = true)
public class AdminJobs {

    public record Event(Instant at, String role, String step, String fromStatus, String toStatus) {}
    public record CaseLine(UUID id, String kind, String status, Instant openedAt, String outcome, Integer refundKes, String decision, Instant closedAt) {}
    public record LocationCheck(String moment, String result, Integer distanceM, Instant at) {}
    public record History(View job, boolean frozen, Ledger.Balance money, List<Event> events, List<CaseLine> cases, List<LocationCheck> locationChecks) {}

    public record Evidence(String role, String text, UUID photoId, Instant at) {}
    public record Contact(boolean reached, String note, Instant at) {}
    /**
     * @param reasons     why the payout was stopped, with commas
     * @param feeWithout  up to this amount the provider keeps, we take no commission (quote jobs), so the app can show the parts while typing
     * @param arrivedAt   "Client not available": when the provider said so at the door. {@code leftAt} is when the report was sent, after the wait
     * @param awardKes    what the provider gets for the trip or the visit, if the admin decides so
     * @param askedBoth   both sides were asked for evidence
     */
    public record Detail(UUID id, UUID jobId, String kind, String status, String service, String size, String client, String provider, Integer amountKes, Integer awardKes, String reasons,
                         String problem, String note, Instant openedAt, Instant readyAt, Instant decideBy, boolean askedBoth, int contactAttempts, int neededAttempts,
                         int heldKes, int commissionPercent, int feeWithout, boolean frozen, List<Evidence> evidence, List<Contact> contacts,
                         String clientsAnswer, Instant callTappedAt, Instant arrivedAt, Instant leftAt, Integer waitedMinutes, List<LocationCheck> locationChecks) {}

    private final JobAccess access;
    private final JobViews views;
    private final Ledger ledger;
    private final com.tasker.catalogue.Settings settings;
    private final JdbcClient db;

    AdminJobs(JobAccess access, JobViews views, Ledger ledger, com.tasker.catalogue.Settings settings, JdbcClient db) {
        this.access = access;
        this.views = views;
        this.ledger = ledger;
        this.settings = settings;
        this.db = db;
    }

    public History history(UUID jobId, UserPrincipal admin) {
        var opened = access.view(jobId, admin);
        return new History(views.view(opened), opened.job().getFrozenAt() != null, ledger.of(jobId),
                db.sql("SELECT at, role, step, from_status, to_status FROM job_events WHERE job_id = ? ORDER BY id").param(jobId).query(Event.class).list(),
                db.sql("SELECT id, kind, status, opened_at, outcome, refund_kes, decision, closed_at FROM cases WHERE job_id = ? ORDER BY opened_at DESC, id").param(jobId)
                        .query(CaseLine.class).list(), checks(jobId));
    }

    public Detail detail(UUID caseId, UserPrincipal admin) {
        UUID jobId = db.sql("SELECT job_id FROM cases WHERE id = ?").param(caseId).query(UUID.class).optional()
                .orElseThrow(() -> new ResourceNotFoundException("Case", "id", caseId));
        Job job = access.view(jobId, admin).job();
        List<Evidence> evidence = db.sql("SELECT role, text, photo_id, at FROM case_evidence WHERE case_id = ? ORDER BY at, id").param(caseId).query(Evidence.class).list();
        List<Contact> contacts = db.sql("SELECT reached, note, at FROM contact_attempts WHERE case_id = ? ORDER BY at, id").param(caseId).query(Contact.class).list();
        return db.sql("SELECT c.*, p.full_name AS provider, z.name AS size, r.answer, r.call_tapped_at, r.opened_at AS arrived_at, r.submitted_at AS left_at FROM cases c JOIN users p ON p.id = c.provider_id JOIN jobs j ON j.id = c.job_id "
                        + "LEFT JOIN service_sizes z ON z.id = j.size_id LEFT JOIN LATERAL (SELECT a.* FROM absence_reports a JOIN visits v ON v.id = a.visit_id WHERE v.job_id = c.job_id "
                        + "AND v.provider_id = c.provider_id ORDER BY a.opened_at DESC LIMIT 1) r ON true WHERE c.id = ?").param(caseId)
                .query((row, n) -> new Detail(caseId, jobId, row.getString("kind"), row.getString("status"), job.getService().getName(), row.getString("size"),
                        job.getClient().getFullName(), row.getString("provider"), row.getObject("amount_kes", Integer.class), award(row.getString("kind"), row.getObject("amount_kes", Integer.class), job), row.getString("reasons"), row.getString("problem"), row.getString("note"),
                        row.getTimestamp("opened_at").toInstant(), row.getTimestamp("ready_at").toInstant(), row.getTimestamp("decide_by").toInstant(),
                        row.getTimestamp("evidence_until") != null, contacts.size(), settings.get("contact_attempts"), ledger.of(jobId).held(), job.getCommissionPercent(),
                        job.getPricingType() == com.tasker.catalogue.Catalogue.PricingType.QUOTE ? job.getPriceKes() : 0, job.getFrozenAt() != null, evidence, contacts,
                        row.getString("answer"), time(row, "call_tapped_at"), time(row, "arrived_at"), time(row, "left_at"),
                        time(row, "left_at") == null ? null : (int) java.time.Duration.between(time(row, "arrived_at"), time(row, "left_at")).toMinutes(), checks(jobId))).single();
    }

    private Integer award(String kind, Integer amount, Job job) {
        return switch (CaseQueue.Kind.valueOf(kind)) {
            case CLIENT_ABSENT -> com.tasker.payment.Money.lateCancelFee(job.getPricingType(), ledger.of(job.getId()).held(), job.getLateCancelKes(), job.getLateCancelPercent());
            case NO_QUOTE, RETURN_FAILED -> job.getPriceKes();
            case LATE_FEE -> amount;
            default -> null;
        };
    }

    private static Instant time(java.sql.ResultSet row, String column) throws java.sql.SQLException {
        return row.getTimestamp(column) == null ? null : row.getTimestamp(column).toInstant();
    }

    private List<LocationCheck> checks(UUID jobId) {
        return db.sql("SELECT moment, result, distance_m, at FROM location_checks WHERE job_id = ? ORDER BY id").param(jobId).query(LocationCheck.class).list();
    }
}
