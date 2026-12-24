package com.tasker.payment;

import com.tasker.admin.AdminActions;
import com.tasker.exception.ApiException;
import com.tasker.exception.ResourceNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Money that leaves: a refund or a payout. Both follow the same rules (docs/FLOWS.md, section 7). A try is saved before it is
 * sent, and a try with an unclear result is never sent again until M-Pesa says it failed.
 */
abstract class Transfers {

    private static final Logger log = LoggerFactory.getLogger(Transfers.class);
    private static final Duration SILENCE = Duration.ofMinutes(10);
    private static final Duration ASK_AGAIN = Duration.ofHours(1);
    private static final Set<String> CERTAINLY_FAILED = Set.of("Failed", "Declined", "Cancelled", "Expired");

    enum Status { READY, SENT, UNKNOWN, FAILED, DONE }

    /** The next try. @param reverses the receipt of the payment to give back, or empty to send money to the phone */
    record Next(UUID jobId, int amountKes, String phone, String reverses) {}

    private record Attempt(UUID id, UUID transferId, String method, String mpesaId, Instant sentAt) {
        /** What M-Pesa can be asked about. For a reversal, only M-Pesa makes the ID. */
        String askAbout() { return method.equals("PAYOUT") ? id.toString() : mpesaId; }
    }
    private record ToSend(UUID id, UUID attemptId, Next next, String token) {}

    /** "Refund" or "Payout": also the start of the names of its two tables. */
    private final String name, table, attempts, key;
    private final PaymentGateway gateway;
    private final Differences differences;
    private final AdminActions actions;
    final JdbcClient db;
    final TransactionTemplate tx;
    final Clock clock;

    Transfers(String name, PaymentGateway gateway, Differences differences, AdminActions actions, JdbcClient db, TransactionTemplate tx, Clock clock) {
        this.name = name;
        String small = name.toLowerCase(java.util.Locale.ROOT);
        this.table = small + "s";
        this.attempts = small + "_attempts";
        this.key = small + "_id";
        this.gateway = gateway;
        this.differences = differences;
        this.actions = actions;
        this.db = db;
        this.tx = tx;
        this.clock = clock;
    }

    /** Where it goes, decided at the moment of sending. */
    abstract Next next(UUID id);

    /** M-Pesa confirmed it. Runs once, in the same transaction. @param receipt can be empty */
    abstract void arrived(UUID id, UUID jobId, int amountKes, String phone, String receipt);

    /** It certainly failed. @param code from M-Pesa, or empty */
    void didNotArrive(UUID id, String code) {}

    /** More reasons to wait, about the row "t". */
    String mayBeSent() { return "true"; }

    // ---- sending and asking

    void sendAndAsk() {
        for (Optional<ToSend> next = claim(); next.isPresent(); next = claim()) send(next.get());
        tx.executeWithoutResult(t -> db.sql("UPDATE " + table + " t SET status = 'UNKNOWN' WHERE status = 'SENT' AND NOT EXISTS "
                + "(SELECT 1 FROM " + attempts + " a WHERE a." + key + " = t.id AND a.sent_at > ?)").param(ago(SILENCE)).update());
        for (UUID attempt : db.sql("SELECT id FROM " + attempts + " WHERE next_question_at <= ? ORDER BY next_question_at LIMIT 50").param(now())
                .query(UUID.class).list()) ask(attempt);
    }

    /** Saved as sent before it is sent. After a crash it counts as unclear, and is not sent twice. Nothing is sent for a frozen job. */
    private Optional<ToSend> claim() {
        return tx.execute(t -> {
            Optional<UUID> found = db.sql("SELECT t.id FROM " + table + " t JOIN jobs j ON j.id = t.job_id WHERE t.status = 'READY' AND j.frozen_at IS NULL AND " + mayBeSent()
                    + " ORDER BY t.created_at LIMIT 1 FOR UPDATE OF t SKIP LOCKED").query(UUID.class).optional();
            if (found.isEmpty()) return Optional.empty();
            UUID id = found.get(), attempt = UUID.randomUUID();
            Next next = next(id);
            String token = Tokens.create();
            db.sql("INSERT INTO " + attempts + " (id, " + key + ", number, method, phone, token_hash, sent_at, next_question_at) "
                            + "SELECT :id, :transfer, count(*) + 1, :method, :phone, :token, :now, :ask FROM " + attempts + " WHERE " + key + " = :transfer")
                    .param("id", attempt).param("transfer", id).param("method", next.reverses() == null ? "PAYOUT" : "REVERSAL")
                    .param("phone", next.reverses() == null ? next.phone() : null, java.sql.Types.VARCHAR)
                    .param("token", Tokens.hash(token)).param("now", now()).param("ask", in(SILENCE)).update();
            db.sql("UPDATE " + table + " SET status = 'SENT' WHERE id = ?").param(id).update();
            return Optional.of(new ToSend(id, attempt, next, token));
        });
    }

    private void send(ToSend it) {
        Next next = it.next();
        GatewayResult answer;
        try {
            answer = next.reverses() != null ? gateway.reverse(next.reverses(), next.amountKes(), it.token())
                    : gateway.payOut(next.phone(), next.amountKes(), it.attemptId().toString(), it.token());
        } catch (RuntimeException e) {
            log.error("{} {}: sending broke off", name, it.id(), e);
            answer = new GatewayResult.Unknown("broke off");
        }
        // M-Pesa's result can be faster than this, so one that is already done or failed stays so.
        switch (answer) {
            case GatewayResult.Accepted accepted ->
                    db.sql("UPDATE " + attempts + " SET mpesa_id = ? WHERE id = ?").params(accepted.reference(), it.attemptId()).update();
            case GatewayResult.Rejected rejected -> {
                log.error("{} {} was refused: {}. An admin must look at it.", name, it.id(), rejected.reason());
                failed(it.id(), it.attemptId(), rejected.reason(), null);
            }
            case GatewayResult.Unknown unknown -> db.sql("UPDATE " + table + " SET status = 'UNKNOWN' WHERE id = ? AND status = 'SENT'").param(it.id()).update();
        }
    }

    private void ask(UUID attemptId) {
        String token = Tokens.create();
        String about = tx.execute(t -> {
            Attempt attempt = attempt("id = ? FOR UPDATE", attemptId).orElseThrow();
            Timestamp next = attempt.sentAt().plus(Payments.GIVE_UP).isAfter(clock.instant().plus(ASK_AGAIN)) ? in(ASK_AGAIN) : null;
            int claimed = db.sql("UPDATE " + attempts + " SET question_token_hash = :token, next_question_at = :next::timestamptz WHERE id = :id AND next_question_at <= :now")
                    .param("token", Tokens.hash(token)).param("next", next, java.sql.Types.TIMESTAMP).param("id", attemptId).param("now", now()).update();
            return claimed == 0 ? null : attempt.askAbout();
        });
        if (about == null) return;
        try {
            gateway.askAboutTransfer(about, token);
        } catch (RuntimeException e) {
            log.error("M-Pesa could not be asked about {} try {}", name, attemptId, e);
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
            db.sql("INSERT INTO mpesa_inbox (kind, source_id, body, at) VALUES (?, ?, ?, ?)").params(kind, attempt.transferId(), body, now()).update();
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
                        failed(attempt.transferId(), attempt.id(), "M-Pesa code " + code, code);
                    }
                }
                case "transfer-timeout" -> unclear(attempt, "M-Pesa ran out of time");
                default -> {
                    if (!result.path("ResultCode").asString("").equals("0")) return true; // no answer to our question
                    String status = parameter(result, "TransactionStatus");
                    if (status.equals("Completed")) done(attempt, parameter(result, "ReceiptNo"));
                    else if (CERTAINLY_FAILED.contains(status)) {
                        if (isDone(attempt)) differences.found(name.toUpperCase(java.util.Locale.ROOT), attempt.transferId(), jobOf(attempt.transferId()),
                                "We counted this " + word() + " as done, and M-Pesa now says: " + status);
                        else failed(attempt.transferId(), attempt.id(), "M-Pesa says " + status, null);
                    }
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
        Status status = lock(attempt.transferId());
        if (status == Status.DONE) { // also the answer to the nightly question
            db.sql("UPDATE " + attempts + " SET next_question_at = NULL WHERE id = ?").param(attempt.id()).update();
            return;
        }
        if (!isLatest(attempt)) {
            log.error("{} {}: M-Pesa now says an earlier try went through. It may have been paid twice.", name, attempt.transferId());
            db.sql("UPDATE " + attempts + " SET problem = 'Went through after it was sent again' WHERE id = ?").param(attempt.id()).update();
            differences.found("TWICE", attempt.transferId(), jobOf(attempt.transferId()), "An earlier try went through after all, so this " + word() + " may be paid twice");
            return;
        }
        UUID id = attempt.transferId();
        String known = receipt.matches("[A-Za-z0-9]{1,50}") ? receipt : null;
        db.sql("UPDATE " + table + " SET status = 'DONE', done_at = ? WHERE id = ?").params(now(), id).update();
        db.sql("UPDATE " + attempts + " SET receipt = ?, next_question_at = NULL WHERE id = ?").params(known, attempt.id()).update();
        Next sent = next(id);
        String phone = db.sql("SELECT phone FROM " + attempts + " WHERE id = ?").param(attempt.id()).query((row, n) -> java.util.Objects.requireNonNullElse(row.getString(1), sent.phone())).single();
        arrived(id, sent.jobId(), sent.amountKes(), phone, known);
    }

    private void failed(UUID transferId, UUID attemptId, String why, String code) {
        tx.executeWithoutResult(t -> {
            Status status = lock(transferId);
            if (status == Status.DONE || !latest(transferId).id().equals(attemptId)) return;
            if (status == Status.READY) return; // an admin already sends it again
            db.sql("UPDATE " + table + " SET status = 'FAILED' WHERE id = ?").param(transferId).update();
            db.sql("UPDATE " + attempts + " SET problem = :why, code = :code, next_question_at = NULL WHERE id = :id").param("why", why)
                    .param("code", code == null ? null : code.substring(0, Math.min(20, code.length())), java.sql.Types.VARCHAR).param("id", attemptId).update();
            didNotArrive(transferId, code);
        });
    }

    private void unclear(Attempt attempt, String why) {
        lock(attempt.transferId());
        if (isLatest(attempt)) {
            db.sql("UPDATE " + table + " SET status = 'UNKNOWN' WHERE id = ? AND status = 'SENT'").param(attempt.transferId()).update();
        }
        db.sql("UPDATE " + attempts + " SET problem = ? WHERE id = ?").params(why, attempt.id()).update();
        log.warn("{} {}: {}", name, attempt.transferId(), why);
    }

    // ---- admins

    /** Asks M-Pesa what happened. The answer comes later. */
    public void recheck(UUID id, UUID adminId) {
        tx.executeWithoutResult(t -> {
            Status status = lock(id);
            if (status != Status.SENT && status != Status.UNKNOWN) throw conflict("NOT_POSSIBLE_NOW", "The result of this " + word() + " is already known.");
            Attempt attempt = latest(id);
            if (attempt.askAbout() == null) {
                throw conflict("NOTHING_TO_ASK", "M-Pesa never gave us a number for this " + word() + ", so we cannot ask. Look for it on the M-Pesa statement.");
            }
            db.sql("UPDATE " + attempts + " SET next_question_at = ? WHERE id = ?").params(now(), attempt.id()).update();
            actions.record(adminId, name.toUpperCase(java.util.Locale.ROOT) + "_RECHECK", id, "Asked M-Pesa again");
        });
    }

    /**
     * Only after a confirmed failure, and only if it can work (see {@link MpesaCodes}). Nobody can type the amount or the phone.
     * @param fixed the admin says that our own M-Pesa account was repaired
     */
    public void retry(UUID id, UUID adminId, String reason, boolean fixed) {
        tx.executeWithoutResult(t -> {
            if (lock(id) != Status.FAILED) {
                throw conflict("NOT_POSSIBLE_NOW", "Only a " + word() + " that certainly failed can be sent again. Ask M-Pesa first.");
            }
            MpesaCodes.Advice advice = advice(id);
            if (!advice.canSendNow() && !(fixed && advice.again() == MpesaCodes.Again.AFTER_FIX)) {
                throw conflict("CANNOT_WORK_" + advice.again(), advice.meaning() + " " + advice.whatToDo());
            }
            db.sql("UPDATE " + table + " SET status = 'READY' WHERE id = ?").param(id).update();
            actions.record(adminId, name.toUpperCase(java.util.Locale.ROOT) + "_RETRY", id, reason);
        });
    }

    /** The nightly check asks once more about what arrived lately. The answer is compared in {@link #message}. */
    void askAgainAboutDoneSince(Instant since) {
        db.sql("UPDATE " + attempts + " a SET next_question_at = ? FROM " + table + " t WHERE t.id = a." + key + " AND t.status = 'DONE' AND t.done_at > ? "
                + "AND a.number = (SELECT max(number) FROM " + attempts + " WHERE " + key + " = t.id) AND (a.method = 'PAYOUT' OR a.mpesa_id IS NOT NULL)")
                .params(now(), Timestamp.from(since)).update();
    }

    /** About the last try. */
    MpesaCodes.Advice advice(UUID id) {
        Next next = next(id);
        return db.sql("SELECT code, sent_at, phone FROM " + attempts + " WHERE " + key + " = ? ORDER BY number DESC LIMIT 1").param(id)
                .query((row, n) -> MpesaCodes.advice(row.getString(1), row.getTimestamp(2).toInstant(), row.getString(3), next.phone(), clock)).single();
    }

    // ---- helpers

    private String word() { return name.toLowerCase(java.util.Locale.ROOT); }

    private boolean isDone(Attempt attempt) { return lock(attempt.transferId()) == Status.DONE; }

    private UUID jobOf(UUID id) {
        return db.sql("SELECT job_id FROM " + table + " WHERE id = ?").param(id).query(UUID.class).single();
    }

    private Status lock(UUID id) {
        return db.sql("SELECT status FROM " + table + " WHERE id = ? FOR UPDATE").param(id).query(String.class).optional().map(Status::valueOf)
                .orElseThrow(() -> new ResourceNotFoundException(name, "id", id));
    }

    private boolean isLatest(Attempt attempt) {
        return latest(attempt.transferId()).id().equals(attempt.id());
    }

    private Attempt latest(UUID id) {
        return attempt(key + " = ? ORDER BY number DESC LIMIT 1", id).orElseThrow();
    }

    private Optional<Attempt> attempt(String where, Object value) {
        return db.sql("SELECT id, " + key + " AS transfer_id, method, mpesa_id, sent_at FROM " + attempts + " WHERE " + where).param(value).query(Attempt.class).optional();
    }

    Timestamp now() { return Timestamp.from(clock.instant()); }
    private Timestamp in(Duration time) { return Timestamp.from(clock.instant().plus(time)); }
    private Timestamp ago(Duration time) { return Timestamp.from(clock.instant().minus(time)); }

    private static ApiException conflict(String code, String message) {
        return new ApiException(HttpStatus.CONFLICT, code, message);
    }
}
