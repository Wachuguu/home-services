package com.tasker.payment;

import tools.jackson.databind.JsonNode;
import com.tasker.admin.AdminActions;
import com.tasker.exception.ApiException;
import com.tasker.exception.PaymentException;
import com.tasker.exception.ResourceNotFoundException;
import com.tasker.job.JobAccess;
import com.tasker.job.JobAccess.Opened;
import com.tasker.job.JobMessages;
import com.tasker.job.JobRules.Role;
import com.tasker.job.JobStep;
import com.tasker.model.Job;
import com.tasker.model.JobStatus;
import com.tasker.payment.Charges.Charge;
import com.tasker.security.UserPrincipal;
import com.tasker.visit.OpenVisits;
import com.tasker.work.Changes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.tasker.catalogue.Catalogue.thousands;
import static com.tasker.job.JobMessages.firstName;

/**
 * Asks a client's phone for money, and decides when it is really paid (docs/FLOWS.md, section 9).
 * Requests to M-Pesa are sent outside database transactions, so a slow answer never blocks a job.
 */
@Service
public class Payments {

    private static final Logger log = LoggerFactory.getLogger(Payments.class);

    static final Duration SLOW = Duration.ofSeconds(60);
    static final Duration GIVE_UP = Duration.ofHours(24);
    private static final int PROMPTS_PER_HOUR = 10;
    static final String UNSETTLED = "('CREATED', 'PENDING', 'UNKNOWN', 'REVIEW')";

    enum Status { CREATED, PENDING, UNKNOWN, REVIEW, SUCCEEDED, FAILED }

    /** What the client's screen shows. Each has its own wording in the app. */
    public enum State { SENDING, ENTER_PIN, CHECKING, REVIEW, PAID, FAILED }

    record Attempt(UUID id, UUID jobId, UUID chargeId, String requestKey, String phone, int amountKes, Status status, String checkoutId,
                   String receipt, String failure, String problem, boolean applied, Instant createdAt) {}

    /** @param receipt empty while M-Pesa has not told us the number yet
     *  @param reason  only for a failed payment */
    public record PaymentView(UUID id, UUID chargeId, State state, int amountKes, String phoneNumber, String receipt, String reason, Instant createdAt) {}
    /** @param chargeId what can be paid now, or empty */
    public record Overview(UUID chargeId, Integer dueKes, Instant payBy, boolean testMode, List<PaymentView> payments) {}
    public record Asked(PaymentView payment, boolean sentNow) {}
    public record AdminPayment(UUID id, UUID jobId, String client, String phoneNumber, int amountKes, String status, String receipt,
                               String checkoutId, String problem, Instant createdAt) {}

    private final JobAccess access;
    private final Charges charges;
    private final Ledger ledger;
    private final Refunds refunds;
    private final OpenVisits visits;
    private final Changes changes;
    private final PaymentGateway gateway;
    private final JobMessages messages;
    private final AdminActions actions;
    private final JdbcClient db;
    private final TransactionTemplate tx;
    private final Clock clock;

    Payments(JobAccess access, Charges charges, Ledger ledger, Refunds refunds, OpenVisits visits, Changes changes, PaymentGateway gateway, JobMessages messages,
             AdminActions actions, JdbcClient db, TransactionTemplate tx, Clock clock) {
        this.access = access;
        this.charges = charges;
        this.ledger = ledger;
        this.refunds = refunds;
        this.visits = visits;
        this.changes = changes;
        this.gateway = gateway;
        this.messages = messages;
        this.actions = actions;
        this.db = db;
        this.tx = tx;
        this.clock = clock;
    }

    // ---- the client

    /** Sends at most one prompt, however often and from however many phones this is called at once. */
    public Asked ask(UUID jobId, UserPrincipal person, String key, UUID chargeId, String phone) {
        String token = Tokens.create();
        record Prepared(Attempt attempt, boolean isNew) {}
        Prepared prepared = tx.execute(t -> {
            Opened opened = access.lock(jobId, person);
            if (opened.role() != Role.CLIENT) access.check(opened, JobStep.PAY); // refuses
            Optional<Attempt> same = find("job_id = ? AND request_key = ?", jobId, key);
            if (same.isPresent()) {
                if (!same.get().chargeId().equals(chargeId) || !same.get().phone().equals(phone)) {
                    throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "KEY_ALREADY_USED", "This request changed on the way. Please try again.");
                }
                return new Prepared(same.get(), false);
            }
            access.check(opened, JobStep.PAY);
            Optional<Attempt> unsettled = find("job_id = ? AND status IN " + UNSETTLED, jobId);
            if (unsettled.isPresent()) return new Prepared(unsettled.get(), false);
            if (opened.job().getStatus() == JobStatus.ACCEPTED && !clock.instant().isBefore(opened.job().getPayBy())) {
                throw conflict("TOO_LATE_TO_PAY", "The time to pay has passed. Choose a provider again. You have not paid anything.");
            }
            Charge charge = charges.open(jobId).filter(open -> open.id().equals(chargeId))
                    .orElseThrow(() -> conflict("NOTHING_TO_PAY", "This does not need to be paid any more. Open the job again to see where it is."));
            if (charge.payBy() != null && !clock.instant().isBefore(charge.payBy())) {
                throw conflict("TOO_LATE_TO_PAY", "The time to pay has passed. You have not paid anything for this. Open the job again to see where it is.");
            }
            refuseFlood(person.getId(), phone);
            UUID id = db.sql("INSERT INTO payment_attempts (job_id, charge_id, client_id, request_key, phone, amount_kes, status, token_hash, created_at) "
                            + "VALUES (?, ?, ?, ?, ?, ?, 'CREATED', ?, ?) RETURNING id")
                    .params(jobId, chargeId, person.getId(), key, phone, charge.amountKes(), Tokens.hash(token), now()).query(UUID.class).single();
            return new Prepared(get(id), true);
        });
        Attempt attempt = prepared.attempt();
        if (!prepared.isNew()) return new Asked(view(attempt), false);

        GatewayResult answer;
        try {
            answer = gateway.requestPayment(phone, attempt.amountKes(), reference(jobId), token);
        } catch (RuntimeException e) {
            log.error("Payment {}: asking M-Pesa broke off", attempt.id(), e);
            answer = new GatewayResult.Unknown("broke off");
        }
        save(attempt.id(), answer);
        if (answer instanceof GatewayResult.Rejected) {
            throw new PaymentException("M-Pesa did not take the request. You have not paid. Please try again.");
        }
        return new Asked(view(get(attempt.id())), true);
    }

    /** M-Pesa's message can be faster than this. So nothing here overwrites what it already changed. */
    private void save(UUID id, GatewayResult answer) {
        switch (answer) {
            case GatewayResult.Accepted accepted -> db.sql("UPDATE payment_attempts SET "
                            + "status = CASE WHEN coalesce(checkout_id, :checkout) = :checkout THEN 'PENDING' ELSE 'REVIEW' END, "
                            + "problem = CASE WHEN coalesce(checkout_id, :checkout) = :checkout THEN problem ELSE 'Two checkout IDs' END, "
                            + "checkout_id = coalesce(checkout_id, :checkout), next_check_at = coalesce(next_check_at, :next) "
                            + "WHERE id = :id AND status = 'CREATED'")
                    .param("checkout", accepted.reference()).param("next", Timestamp.from(get(id).createdAt().plusSeconds(30))).param("id", id).update();
            case GatewayResult.Rejected rejected ->
                    db.sql("UPDATE payment_attempts SET status = 'FAILED', failure = 'NOT_SENT' WHERE id = ? AND status = 'CREATED'").param(id).update();
            case GatewayResult.Unknown unknown ->
                    db.sql("UPDATE payment_attempts SET status = 'UNKNOWN' WHERE id = ? AND status = 'CREATED'").param(id).update();
        }
    }

    /** Stops someone from flooding a phone with prompts: their own, or somebody else's. */
    private void refuseFlood(UUID clientId, String phone) {
        db.sql("SELECT pg_advisory_xact_lock(hashtextextended('prompt:' || ?, 0))").param(phone).query((row, n) -> 1).single();
        Timestamp since = Timestamp.from(clock.instant().minus(Duration.ofHours(1)));
        if (db.sql("SELECT greatest((SELECT count(*) FROM payment_attempts WHERE phone = :phone AND created_at > :since), "
                        + "(SELECT count(*) FROM payment_attempts WHERE client_id = :client AND created_at > :since))")
                .param("phone", phone).param("client", clientId).param("since", since).query(Integer.class).single() >= PROMPTS_PER_HOUR) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "TOO_MANY_TRIES", "Too many payment requests. Please wait an hour. You have not paid.");
        }
    }

    public Overview overview(UUID jobId, UserPrincipal person) {
        return tx.execute(t -> {
            Job job = access.viewPayments(jobId, person).job();
            Optional<Charge> open = charges.open(jobId);
            List<PaymentView> payments = db.sql("SELECT * FROM payment_attempts WHERE job_id = ? ORDER BY created_at DESC, status = 'FAILED', id")
                    .param(jobId).query(Attempt.class).list().stream().map(this::view).toList();
            // Only the M-Pesa sandbox is accepted at all (SecretsCheck), so this is always a test.
            return new Overview(open.map(Charge::id).orElse(null), open.map(Charge::amountKes).orElse(null),
                    open.map(Charge::payBy).orElse(job.getPayBy()), true, payments);
        });
    }

    private PaymentView view(Attempt attempt) {
        boolean slow = !clock.instant().isBefore(attempt.createdAt().plus(SLOW));
        State state = switch (attempt.status()) {
            case CREATED -> slow ? State.CHECKING : State.SENDING;
            case PENDING -> slow ? State.CHECKING : State.ENTER_PIN;
            case UNKNOWN -> State.CHECKING;
            case REVIEW -> State.REVIEW;
            case SUCCEEDED -> State.PAID;
            case FAILED -> State.FAILED;
        };
        return new PaymentView(attempt.id(), attempt.chargeId(), state, attempt.amountKes(), attempt.phone(), state == State.PAID ? attempt.receipt() : null,
                state == State.FAILED ? reason(attempt.failure()) : null, attempt.createdAt());
    }

    private static String reason(String failure) {
        return switch (failure == null ? "" : failure) {
            case "1" -> "There was not enough money on M-Pesa.";
            case "1032" -> "The payment was cancelled on the phone.";
            case "1037" -> "We could not reach the phone. Check that it is on and has signal.";
            case "1019" -> "The time to enter the PIN ran out.";
            case "2001" -> "The M-Pesa PIN was wrong.";
            case "17" -> "M-Pesa needs a short break between payments. Wait 2 minutes.";
            case "NOT_SENT" -> "M-Pesa did not take the request.";
            default -> "M-Pesa could not finish the payment.";
        };
    }

    // ---- what M-Pesa says

    /**
     * M-Pesa's message about a payment request. It never confirms anything: it only makes us ask M-Pesa ourselves, sooner.
     * @return false when nobody was given this token
     */
    boolean message(String token, String body, JsonNode json) {
        return tx.execute(t -> {
            Optional<Attempt> known = find("token_hash = ? FOR UPDATE", Tokens.hash(token));
            if (known.isEmpty()) return false;
            Attempt attempt = known.get();
            db.sql("INSERT INTO mpesa_inbox (kind, source_id, body, at) VALUES ('stk', ?, ?, ?)").params(attempt.id(), body, now()).update();
            JsonNode message = json.path("Body").path("stkCallback");
            String checkout = message.path("CheckoutRequestID").asString("");
            String receipt = null;
            String problem = null;
            if (!checkout.isEmpty() && !checkout.equals(attempt.checkoutId())
                    && (attempt.checkoutId() != null || checkout.length() > 100 || taken("checkout_id", checkout))) {
                problem = "The message is about another request";
            } else if (message.path("ResultCode").asString("").equals("0")) {
                JsonNode amount = item(message, "Amount");
                receipt = item(message, "MpesaReceiptNumber").asString("");
                if (!amount.isNumber() || amount.decimalValue().compareTo(java.math.BigDecimal.valueOf(attempt.amountKes())) != 0) {
                    problem = "The message has a different amount: " + amount.asString("none");
                } else if (!receipt.matches("[A-Za-z0-9]{1,50}")) {
                    receipt = null;
                } else if (!receipt.equals(attempt.receipt()) && (attempt.receipt() != null || taken("receipt", receipt))) {
                    problem = "The receipt " + receipt + " belongs to another payment";
                }
            }
            if (problem != null) {
                log.error("Payment {}: {}", attempt.id(), problem);
                // A finished payment stays finished. A failed one is asked about again, and never used for the job.
                db.sql("UPDATE payment_attempts SET problem = :problem, status = CASE WHEN status IN " + UNSETTLED + " THEN 'REVIEW' ELSE status END, "
                                + "next_check_at = CASE WHEN status = 'FAILED' THEN :now::timestamptz END WHERE id = :id")
                        .param("problem", problem.length() > 200 ? problem.substring(0, 200) : problem).param("now", now()).param("id", attempt.id()).update();
                return true;
            }
            db.sql("UPDATE payment_attempts SET checkout_id = coalesce(checkout_id, :checkout), receipt = coalesce(receipt, :receipt), "
                            + "next_check_at = CASE WHEN status IN ('SUCCEEDED', 'REVIEW') THEN next_check_at ELSE :now::timestamptz END WHERE id = :id")
                    .param("checkout", checkout.isEmpty() ? null : checkout, java.sql.Types.VARCHAR).param("receipt", receipt, java.sql.Types.VARCHAR)
                    .param("now", now()).param("id", attempt.id()).update();
            return true;
        });
    }

    private static JsonNode item(JsonNode message, String name) {
        for (JsonNode item : message.path("CallbackMetadata").path("Item")) {
            if (name.equals(item.path("Name").asString(""))) return item.path("Value");
        }
        return tools.jackson.databind.node.MissingNode.getInstance();
    }

    private boolean taken(String column, String value) {
        return find(column + " = ?", value).isPresent();
    }

    /** Asks M-Pesa about one payment. */
    void check(UUID id) {
        Attempt attempt = get(id);
        if (attempt.checkoutId() == null || attempt.status() == Status.SUCCEEDED) return;
        switch (gateway.checkPayment(attempt.checkoutId())) {
            case PaymentCheck.Paid paid -> tx.executeWithoutResult(t -> succeeded(attempt.jobId(), id));
            case PaymentCheck.Failed failed -> db.sql("UPDATE payment_attempts SET status = 'FAILED', failure = ?, next_check_at = NULL "
                    + "WHERE id = ? AND status <> 'SUCCEEDED'").params(failed.code(), id).update();
            case PaymentCheck.NotClear notClear -> { } // the next check is already planned
        }
    }

    /** The payment, the records and the job change together, or not at all. */
    private void succeeded(UUID jobId, UUID id) {
        Opened opened = access.lockForSystem(jobId);
        Job job = opened.job();
        Attempt attempt = find("id = ? FOR UPDATE", id).orElseThrow();
        if (attempt.status() == Status.SUCCEEDED) return;
        boolean booking = job.getStatus() == JobStatus.ACCEPTED;
        boolean applied = attempt.problem() == null && (booking || job.getStatus() == JobStatus.INSPECTING || job.getStatus() == JobStatus.IN_PROGRESS)
                && charges.paid(attempt.chargeId());
        db.sql("UPDATE payment_attempts SET status = 'SUCCEEDED', failure = NULL, applied = ?, next_check_at = NULL WHERE id = ?")
                .params(applied, id).update();
        ledger.received(jobId, id, attempt.amountKes());
        String amount = "KES " + thousands(attempt.amountKes());
        if (applied && !booking) {
            changes.paid(opened, attempt.chargeId());
        } else if (applied) {
            access.move(opened, JobStep.PAYMENT_CONFIRMED, JobStatus.BOOKED);
            String code = visits.open(jobId, job.getProvider().getId());
            String service = job.getService().getName();
            messages.sms(job.getClient(), "You paid " + amount + ". " + firstName(job.getProvider()) + " is booked for " + service
                    + ". Your start code is " + code + ". Give it only at your door. Open Zeidi to see how to reach each other.");
            messages.sms(job.getProvider(), firstName(job.getClient()) + " has paid, so " + service + " is booked. Open Zeidi to see the place and how to reach each other.");
        } else {
            refunds.decide(jobId, id, attempt.amountKes(), "NOT_NEEDED");
            messages.sms(job.getClient(), "We got " + amount + " that your job did not need. We are sending all of it back to the phone that paid.");
        }
    }

    // ---- admins

    public List<AdminPayment> list(String status) {
        return db.sql("SELECT p.id, p.job_id, u.full_name AS client, p.phone AS phone_number, p.amount_kes, p.status, p.receipt, p.checkout_id, p.problem, "
                        + "p.created_at FROM payment_attempts p JOIN users u ON u.id = p.client_id WHERE (:status::text IS NULL OR p.status = :status) "
                        + "ORDER BY p.created_at DESC, p.id LIMIT 100")
                .param("status", status, java.sql.Types.VARCHAR).query(AdminPayment.class).list();
    }

    /** Asks M-Pesa again. The admin cannot say what the answer is (ADM-05). */
    public void recheck(UUID id, UUID adminId) {
        tx.executeWithoutResult(t -> {
            Attempt attempt = forAdmin(id);
            if (attempt.status() == Status.SUCCEEDED) throw conflict("NOT_POSSIBLE_NOW", "M-Pesa already confirmed this payment.");
            if (attempt.checkoutId() == null) {
                throw conflict("NOTHING_TO_ASK", "M-Pesa never gave us a number for this payment, so we cannot ask. Look for it on the M-Pesa statement.");
            }
            db.sql("UPDATE payment_attempts SET next_check_at = ? WHERE id = ?").params(now(), id).update();
            actions.record(adminId, "PAYMENT_RECHECK", id, "Asked M-Pesa again");
        });
    }

    /** Only for a payment nobody can explain, after looking at the M-Pesa statement. If money comes after all, it is still found. */
    public void markFailed(UUID id, UUID adminId, String reason) {
        tx.executeWithoutResult(t -> {
            if (forAdmin(id).status() != Status.REVIEW) {
                throw conflict("NOT_POSSIBLE_NOW", "Only a payment that waits for our team can be marked as failed.");
            }
            db.sql("UPDATE payment_attempts SET status = 'FAILED', failure = 'NOT_FOUND', next_check_at = NULL WHERE id = ?").param(id).update();
            actions.record(adminId, "PAYMENT_MARKED_FAILED", id, reason);
        });
    }

    // ---- helpers

    private Attempt forAdmin(UUID id) {
        return find("id = ? FOR UPDATE", id).orElseThrow(() -> new ResourceNotFoundException("Payment", "id", id));
    }

    private Attempt get(UUID id) {
        return find("id = ?", id).orElseThrow();
    }

    private Optional<Attempt> find(String where, Object... values) {
        return db.sql("SELECT * FROM payment_attempts WHERE " + where).params(values).query(Attempt.class).optional();
    }

    /** M-Pesa shows at most 12 characters. */
    private static String reference(UUID jobId) {
        return "ZD" + jobId.toString().replace("-", "").substring(0, 10).toUpperCase(java.util.Locale.ROOT);
    }

    private Timestamp now() {
        return Timestamp.from(clock.instant());
    }

    private static ApiException conflict(String code, String message) {
        return new ApiException(HttpStatus.CONFLICT, code, message);
    }
}
