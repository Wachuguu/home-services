package com.tasker.payment;

import com.tasker.admin.AdminActions;
import com.tasker.exception.ApiException;
import com.tasker.exception.ResourceNotFoundException;
import com.tasker.job.JobAccess;
import com.tasker.job.JobMessages;
import com.tasker.security.UserPrincipal;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static com.tasker.catalogue.Catalogue.thousands;

/**
 * Money going back (docs/FLOWS.md, section 7). It goes to the phone that paid, and a try with an unclear
 * result is never sent again until M-Pesa says it failed.
 */
@Service
public class Refunds {

    private static final Logger log = LoggerFactory.getLogger(Refunds.class);
    private static final Duration SILENCE = Duration.ofMinutes(10);
    private static final Duration ASK_AGAIN = Duration.ofHours(1);
    private static final Set<String> CERTAINLY_FAILED = Set.of("Failed", "Declined", "Cancelled", "Expired");

    enum Status { READY, SENT, UNKNOWN, FAILED, DONE }

    /** What the client sees. DELAYED: our team looks after it, and the client has nothing to do. */
    public enum State { WAITING, SENT, DELAYED, DONE }
    public record RefundView(UUID id, State state, int amountKes, String phoneNumber, String receipt, Instant createdAt) {}
    public record AdminRefund(UUID id, UUID jobId, UUID paymentId, String client, String phoneNumber, int amountKes, String status, String reason,
                              int tries, String method, String problem, Instant createdAt) {}

    private record Refund(UUID id, UUID jobId, int amountKes, Status status, Instant createdAt, String phone, int paidKes, String paymentReceipt) {}
    private record Attempt(UUID id, UUID refundId, String method, String mpesaId, Instant sentAt) {
        /** What M-Pesa can be asked about. For a reversal, only M-Pesa makes the ID. */
        String askAbout() { return method.equals("PAYOUT") ? id.toString() : mpesaId; }
    }
    private record ToSend(UUID attemptId, Refund refund, String token) {}

    private final JobAccess access;
    private final Ledger ledger;
    private final PaymentGateway gateway;
    private final JobMessages messages;
    private final AdminActions actions;
    private final JdbcClient db;
    private final TransactionTemplate tx;
    private final Clock clock;

    Refunds(JobAccess access, Ledger ledger, PaymentGateway gateway, JobMessages messages, AdminActions actions, JdbcClient db,
            TransactionTemplate tx, Clock clock) {
        this.access = access;
        this.ledger = ledger;
        this.gateway = gateway;
        this.messages = messages;
        this.actions = actions;
        this.db = db;
        this.tx = tx;
        this.clock = clock;
    }

    /** Part of the change that makes the refund necessary. Sending follows by itself. */
    void decide(UUID jobId, UUID paymentId, int amountKes, String reason) {
        UUID id = db.sql("INSERT INTO refunds (job_id, payment_id, amount_kes, reason, status, created_at) VALUES (?, ?, ?, ?, 'READY', ?) RETURNING id")
                .params(jobId, paymentId, amountKes, reason, now()).query(UUID.class).single();
        ledger.refundDecided(jobId, id, amountKes);
    }

    // ---- sending and asking

    @Scheduled(fixedDelay = 5_000, initialDelay = 15_000)
    public void run() {
        for (Optional<ToSend> next = claim(); next.isPresent(); next = claim()) send(next.get());
        tx.executeWithoutResult(t -> db.sql("UPDATE refunds SET status = 'UNKNOWN' WHERE status = 'SENT' AND NOT EXISTS "
                + "(SELECT 1 FROM refund_attempts a WHERE a.refund_id = refunds.id AND a.sent_at > ?)").param(ago(SILENCE)).update());
        for (UUID attempt : db.sql("SELECT id FROM refund_attempts WHERE next_question_at <= ? ORDER BY next_question_at LIMIT 50").param(now())
                .query(UUID.class).list()) ask(attempt);
    }

    /** Saved as sent before it is sent. After a crash it counts as unclear, and is not sent twice. */
    private Optional<ToSend> claim() {
        return tx.execute(t -> {
            Optional<UUID> id = db.sql("SELECT id FROM refunds WHERE status = 'READY' ORDER BY created_at LIMIT 1 FOR UPDATE SKIP LOCKED").query(UUID.class).optional();
            if (id.isEmpty()) return Optional.empty();
            Refund refund = get(id.get());
            String token = Tokens.create();
            UUID attempt = UUID.randomUUID();
            // A reversal gives back exactly one whole payment, so it can never pay too much.
            String method = refund.paymentReceipt() != null && refund.amountKes() == refund.paidKes() ? "REVERSAL" : "PAYOUT";
            db.sql("INSERT INTO refund_attempts (id, refund_id, number, method, token_hash, sent_at, next_question_at) "
                            + "SELECT :id, :refund, count(*) + 1, :method, :token, :now, :ask FROM refund_attempts WHERE refund_id = :refund")
                    .param("id", attempt).param("refund", refund.id()).param("method", method).param("token", Tokens.hash(token))
                    .param("now", now()).param("ask", in(SILENCE)).update();
            db.sql("UPDATE refunds SET status = 'SENT' WHERE id = ?").param(refund.id()).update();
            return Optional.of(new ToSend(attempt, refund, token));
        });
    }

    private void send(ToSend next) {
        Refund refund = next.refund();
        GatewayResult answer;
        try {
            answer = latest(refund.id()).method().equals("REVERSAL")
                    ? gateway.reverse(refund.paymentReceipt(), refund.amountKes(), next.token())
                    : gateway.payOut(refund.phone(), refund.amountKes(), next.attemptId().toString(), next.token());
        } catch (RuntimeException e) {
            log.error("Refund {}: sending broke off", refund.id(), e);
            answer = new GatewayResult.Unknown("broke off");
        }
        // M-Pesa's result can be faster than this, so a refund that is already done or failed stays so.
        switch (answer) {
            case GatewayResult.Accepted accepted ->
                    db.sql("UPDATE refund_attempts SET mpesa_id = ? WHERE id = ?").params(accepted.reference(), next.attemptId()).update();
            case GatewayResult.Rejected rejected -> {
                log.error("Refund {} was refused: {}. An admin must look at it.", refund.id(), rejected.reason());
                failed(refund.id(), next.attemptId(), rejected.reason());
            }
            case GatewayResult.Unknown unknown -> db.sql("UPDATE refunds SET status = 'UNKNOWN' WHERE id = ? AND status = 'SENT'").param(refund.id()).update();
        }
    }

    private void ask(UUID attemptId) {
        String token = Tokens.create();
        String about = tx.execute(t -> {
            Attempt attempt = attempt("id = ? FOR UPDATE", attemptId).orElseThrow();
            Timestamp next = attempt.sentAt().plus(Payments.GIVE_UP).isAfter(clock.instant().plus(ASK_AGAIN)) ? in(ASK_AGAIN) : null;
            int claimed = db.sql("UPDATE refund_attempts SET question_token_hash = :token, next_question_at = :next::timestamptz WHERE id = :id AND next_question_at <= :now")
                    .param("token", Tokens.hash(token)).param("next", next, java.sql.Types.TIMESTAMP).param("id", attemptId).param("now", now()).update();
            return claimed == 0 ? null : attempt.askAbout();
        });
        if (about == null) return;
        try {
            gateway.askAboutTransfer(about, token);
        } catch (RuntimeException e) {
            log.error("M-Pesa could not be asked about refund try {}", attemptId, e);
        }
    }

    // ---- what M-Pesa says

    /** @return false when nobody was given this token */
    boolean message(String kind, String token, String body, JsonNode json) {
        return tx.execute(t -> {
            String column = kind.equals("transfer-check") ? "question_token_hash" : "token_hash";
            Optional<Attempt> known = attempt(column + " = ?", Tokens.hash(token));
            if (known.isEmpty()) return false;
            Attempt attempt = known.get();
            db.sql("INSERT INTO mpesa_inbox (kind, source_id, body, at) VALUES (?, ?, ?, ?)").params(kind, attempt.refundId(), body, now()).update();
            JsonNode result = json.path("Result");
            switch (kind) {
                case "transfer" -> {
                    String code = result.path("ResultCode").asString("");
                    if (!attempt.id().toString().equals(result.path("OriginatorConversationID").asString(""))
                            && (attempt.mpesaId() == null || !attempt.mpesaId().equals(result.path("ConversationID").asString("")))) {
                        unclear(attempt, "A result about another transfer");
                    } else if (code.equals("0")) {
                        done(attempt, result.path("TransactionID").asString(""));
                    } else if (code.isEmpty() || code.equals("R000001")) { // "already reversed": the money may be back
                        unclear(attempt, "Result code '" + code + "'");
                    } else {
                        failed(attempt.refundId(), attempt.id(), "M-Pesa code " + code);
                    }
                }
                case "transfer-timeout" -> unclear(attempt, "M-Pesa ran out of time");
                default -> {
                    if (!result.path("ResultCode").asString("").equals("0")) return true; // no answer to our question
                    String status = parameter(result, "TransactionStatus");
                    if (status.equals("Completed")) done(attempt, parameter(result, "ReceiptNo"));
                    else if (CERTAINLY_FAILED.contains(status)) failed(attempt.refundId(), attempt.id(), "M-Pesa says " + status);
                }
            }
            return true;
        });
    }

    private static String parameter(JsonNode result, String key) {
        for (JsonNode item : result.path("ResultParameters").path("ResultParameter")) {
            if (key.equals(item.path("Key").asString(""))) return item.path("Value").asString("");
        }
        return "";
    }

    private void done(Attempt attempt, String receipt) {
        Status status = lock(attempt.refundId());
        if (status == Status.DONE) return;
        if (!isLatest(attempt)) {
            log.error("Refund {}: M-Pesa now says an earlier try went through. It may have been paid twice.", attempt.refundId());
            db.sql("UPDATE refund_attempts SET problem = 'Went through after it was sent again' WHERE id = ?").param(attempt.id()).update();
            return;
        }
        Refund refund = get(attempt.refundId());
        db.sql("UPDATE refunds SET status = 'DONE', done_at = ? WHERE id = ?").params(now(), refund.id()).update();
        db.sql("UPDATE refund_attempts SET receipt = ?, next_question_at = NULL WHERE id = ?")
                .params(receipt.matches("[A-Za-z0-9]{1,50}") ? receipt : null, attempt.id()).update();
        ledger.refundSent(refund.jobId(), refund.id(), refund.amountKes());
        messages.sms(refund.phone(), "Your refund of KES " + thousands(refund.amountKes()) + " from Zeidi is on your M-Pesa.");
    }

    private void failed(UUID refundId, UUID attemptId, String why) {
        tx.executeWithoutResult(t -> {
            Status status = lock(refundId);
            if (status == Status.DONE || !latest(refundId).id().equals(attemptId)) return;
            if (status == Status.READY) return; // an admin already sends it again
            db.sql("UPDATE refunds SET status = 'FAILED' WHERE id = ?").param(refundId).update();
            db.sql("UPDATE refund_attempts SET problem = ?, next_question_at = NULL WHERE id = ?").params(why, attemptId).update();
        });
    }

    private void unclear(Attempt attempt, String why) {
        lock(attempt.refundId());
        if (isLatest(attempt)) {
            db.sql("UPDATE refunds SET status = 'UNKNOWN' WHERE id = ? AND status = 'SENT'").param(attempt.refundId()).update();
        }
        db.sql("UPDATE refund_attempts SET problem = ? WHERE id = ?").params(why, attempt.id()).update();
        log.warn("Refund {}: {}", attempt.refundId(), why);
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
                .param("status", status, java.sql.Types.VARCHAR).query(AdminRefund.class).list();
    }

    /** Asks M-Pesa what happened. The answer comes later. */
    public void recheck(UUID id, UUID adminId) {
        tx.executeWithoutResult(t -> {
            Status status = lock(id);
            if (status != Status.SENT && status != Status.UNKNOWN) throw conflict("NOT_POSSIBLE_NOW", "The result of this refund is already known.");
            Attempt attempt = latest(id);
            if (attempt.askAbout() == null) {
                throw conflict("NOTHING_TO_ASK", "M-Pesa never gave us a number for this refund, so we cannot ask. Look for it on the M-Pesa statement.");
            }
            db.sql("UPDATE refund_attempts SET next_question_at = ? WHERE id = ?").params(now(), attempt.id()).update();
            actions.record(adminId, "REFUND_RECHECK", id, "Asked M-Pesa again");
        });
    }

    /** Only after a confirmed failure. The amount and the phone stay the same: nobody can type them. */
    public void retry(UUID id, UUID adminId, String reason) {
        tx.executeWithoutResult(t -> {
            if (lock(id) != Status.FAILED) {
                throw conflict("NOT_POSSIBLE_NOW", "Only a refund that certainly failed can be sent again. Ask M-Pesa first.");
            }
            db.sql("UPDATE refunds SET status = 'READY' WHERE id = ?").param(id).update();
            actions.record(adminId, "REFUND_RETRY", id, reason);
        });
    }

    // ---- helpers

    private Status lock(UUID id) {
        return db.sql("SELECT status FROM refunds WHERE id = ? FOR UPDATE").param(id).query(String.class).optional().map(Status::valueOf)
                .orElseThrow(() -> new ResourceNotFoundException("Refund", "id", id));
    }

    private Refund get(UUID id) {
        return db.sql("SELECT r.id, r.job_id, r.amount_kes, r.status, r.created_at, p.phone, p.amount_kes AS paid_kes, p.receipt AS payment_receipt "
                + "FROM refunds r JOIN payment_attempts p ON p.id = r.payment_id WHERE r.id = ?").param(id).query(Refund.class).single();
    }

    private boolean isLatest(Attempt attempt) {
        return latest(attempt.refundId()).id().equals(attempt.id());
    }

    private Attempt latest(UUID refundId) {
        return attempt("refund_id = ? ORDER BY number DESC LIMIT 1", refundId).orElseThrow();
    }

    private Optional<Attempt> attempt(String where, Object value) {
        return db.sql("SELECT id, refund_id, method, mpesa_id, sent_at FROM refund_attempts WHERE " + where).param(value).query(Attempt.class).optional();
    }

    private Timestamp now() { return Timestamp.from(clock.instant()); }
    private Timestamp in(Duration time) { return Timestamp.from(clock.instant().plus(time)); }
    private Timestamp ago(Duration time) { return Timestamp.from(clock.instant().minus(time)); }

    private static ApiException conflict(String code, String message) {
        return new ApiException(HttpStatus.CONFLICT, code, message);
    }
}
