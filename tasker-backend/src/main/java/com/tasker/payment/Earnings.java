package com.tasker.payment;

import com.tasker.account.PhoneNumbers;
import com.tasker.catalogue.Catalogue.PricingType;
import com.tasker.catalogue.Settings;
import com.tasker.model.UserRole;
import com.tasker.security.UserPrincipal;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

/** What a provider earned, job by job (PROV-03). Only jobs that are finished, or that ended with a fee. */
@Service
@Transactional(readOnly = true)
public class Earnings {

    /** DELAYED: our team looks after it, and the provider has nothing to do. */
    public enum State { WAITING_FOR_CLIENT, UNDER_REVIEW, NEW_NUMBER, ON_ITS_WAY, DELAYED, SENT }

    /**
     * @param payoutsFrom     after a new number: nothing is sent before this
     * @param newNumberHours  how long payments pause after a change, to show before it
     * @param numberIsChecked an admin compares the ID for a lost number. Until then nothing is sent
     */
    public record Overview(int sentThisMonthKes, int sentThisMonthJobs, String payoutNumber, Instant payoutsFrom, int newNumberHours, boolean numberIsChecked, List<Line> jobs) {}

    /**
     * Paid = refund + commission + what the provider gets. Before the job is settled, these are the amounts if nothing changes.
     * @param until       WAITING_FOR_CLIENT: paid then without an answer. UNDER_REVIEW: decided by then. NEW_NUMBER: sent after that
     * @param newProvider the reason for the review, so nobody thinks they did something wrong
     */
    public record Line(UUID jobId, String service, String size, Integer hours, Instant startsAt, int paidKes, int refundKes, int commissionKes, int youGetKes,
                       State state, Instant until, String receipt, boolean newProvider) {}

    private static final ZoneId NAIROBI = ZoneId.of("Africa/Nairobi");

    private final Settings settings;
    private final JdbcClient db;
    private final Clock clock;

    Earnings(Settings settings, JdbcClient db, Clock clock) {
        this.settings = settings;
        this.db = db;
        this.clock = clock;
    }

    public Overview of(UserPrincipal person) {
        if (person.getRole() != UserRole.PROVIDER) {
            throw new AccessDeniedException("Only providers earn");
        }
        UUID me = person.getId();
        Timestamp month = Timestamp.from(clock.instant().atZone(NAIROBI).toLocalDate().withDayOfMonth(1).atStartOfDay(NAIROBI).toInstant());
        Instant from = db.sql("SELECT payout_phone_changed_at FROM users WHERE id = ?").param(me).query((row, n) -> java.util.Optional.ofNullable(row.getTimestamp(1)))
                .single().map(at -> at.toInstant().plus(Duration.ofHours(settings.get("payout_number_hold_hours")))).filter(at -> at.isAfter(clock.instant())).orElse(null);
        return db.sql("SELECT coalesce(sum(p.amount_kes), 0)::int, count(p.id)::int, coalesce(u.payout_phone, u.phone_number), "
                        + "EXISTS (SELECT 1 FROM payout_number_checks n WHERE n.provider_id = u.id AND n.status = 'PENDING') FROM users u "
                        + "LEFT JOIN payouts p ON p.provider_id = u.id AND p.done_at >= ? WHERE u.id = ? GROUP BY u.id").params(month, me)
                .query((row, n) -> new Overview(row.getInt(1), row.getInt(2), PhoneNumbers.masked(row.getString(3)), from, settings.get("payout_number_hold_hours"), row.getBoolean(4), lines(me, from, row.getBoolean(4)))).single();
    }

    private List<Line> lines(UUID me, Instant numberFrom, boolean checked) {
        return db.sql("""
                SELECT j.*, s.name AS service, z.name AS size, o.id IS NOT NULL AS settled, o.amount_kes AS payout, o.status AS payout_status, a.receipt, c.decide_by, c.id IS NOT NULL AS held,
                       c.amount_kes AS doubtful, coalesce(c.reasons, '') AS reasons, EXISTS (SELECT 1 FROM cases WHERE job_id = j.id AND kind = 'SAFETY' AND status = 'OPEN') AS waits, m.paid, m.refund
                FROM jobs j JOIN services s ON s.id = j.category_id LEFT JOIN service_sizes z ON z.id = j.size_id
                LEFT JOIN payouts o ON o.job_id = j.id AND o.provider_id = :me
                LEFT JOIN LATERAL (SELECT receipt FROM payout_attempts WHERE payout_id = o.id ORDER BY number DESC LIMIT 1) a ON true
                LEFT JOIN LATERAL (SELECT * FROM cases WHERE job_id = j.id AND provider_id = :me AND status = 'OPEN'
                    AND kind IN ('LATE_FEE', 'HELD_PAYOUT', 'RETURN_FAILED', 'DISPUTE') ORDER BY decide_by LIMIT 1) c ON true
                CROSS JOIN LATERAL (SELECT coalesce(sum(amount_kes), 0)::int AS paid, coalesce(sum((SELECT sum(amount_kes) FROM refunds WHERE payment_id = p.id)), 0)::int AS refund
                    FROM payment_attempts p WHERE p.job_id = j.id AND p.applied) m
                WHERE (o.id IS NOT NULL OR j.provider_id = :me AND (j.status IN ('AWAITING_CONFIRMATION', 'DISPUTED') OR c.kind = 'LATE_FEE'))
                ORDER BY j.starts_at DESC, j.id LIMIT 100""").param("me", me).query((row, n) -> {
            int paid = row.getInt("paid"), refund = row.getInt("refund"), gets;
            if (row.getBoolean("settled")) {
                gets = row.getInt("payout");
            } else if (row.getObject("doubtful") != null) {
                gets = row.getInt("doubtful"); // a late fee, without commission
            } else {
                gets = Money.split(PricingType.valueOf(row.getString("pricing_type")), paid - refund, 0, row.getInt("commission_percent"), row.getInt("price_kes")).provider();
            }
            State state = state(row.getString("payout_status"), row.getBoolean("held") || row.getString("status").equals("DISPUTED"), row.getBoolean("waits"), numberFrom != null || checked);
            Timestamp until = switch (state) {
                case WAITING_FOR_CLIENT -> row.getTimestamp("confirm_by");
                case UNDER_REVIEW -> row.getTimestamp("decide_by");
                case NEW_NUMBER -> numberFrom == null ? null : Timestamp.from(numberFrom);
                case ON_ITS_WAY, DELAYED, SENT -> null;
            };
            return new Line(row.getObject("id", UUID.class), row.getString("service"), row.getString("size"), row.getObject("hours", Integer.class),
                    row.getTimestamp("starts_at").toInstant(), paid, refund, paid - refund - gets, gets, state, until == null ? null : until.toInstant(),
                    state == State.SENT ? row.getString("receipt") : null, state == State.UNDER_REVIEW && row.getString("reasons").contains("NEW_PROVIDER"));
        }).list();
    }

    /** @param waits our team looks at something first. The provider only reads "Payment check" */
    private static State state(String payout, boolean held, boolean waits, boolean newNumber) {
        if (payout == null) return held ? State.UNDER_REVIEW : State.WAITING_FOR_CLIENT;
        return switch (Transfers.Status.valueOf(payout)) {
            case READY -> waits ? State.UNDER_REVIEW : newNumber ? State.NEW_NUMBER : State.ON_ITS_WAY;
            case SENT -> State.ON_ITS_WAY;
            case UNKNOWN, FAILED -> State.DELAYED;
            case DONE -> State.SENT;
        };
    }
}
