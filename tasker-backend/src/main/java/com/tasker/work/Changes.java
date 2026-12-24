package com.tasker.work;

import com.tasker.catalogue.Catalogue.PricingType;
import com.tasker.catalogue.Settings;
import com.tasker.exception.ApiException;
import com.tasker.exception.ResourceNotFoundException;
import com.tasker.job.JobAccess;
import com.tasker.job.JobAccess.Opened;
import com.tasker.job.JobMessages;
import com.tasker.job.JobPhotos;
import com.tasker.job.JobRules;
import com.tasker.job.JobRules.Role;
import com.tasker.job.JobStep;
import com.tasker.job.JobViews;
import com.tasker.job.JobViews.View;
import com.tasker.job.WorkViews;
import com.tasker.model.Job;
import com.tasker.model.JobStatus;
import com.tasker.payment.Charges;
import com.tasker.payment.Settlements;
import com.tasker.security.UserPrincipal;
import com.tasker.visit.CallOut;
import com.tasker.visit.CaseQueue;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.sql.Types;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import static com.tasker.catalogue.Catalogue.thousands;
import static com.tasker.job.JobMessages.firstName;

/**
 * What both sides agree on during the job: the labour quote, another size, extra hours, extra labour (docs/FLOWS.md, sections 4 and 5).
 * One at a time. The server works out every amount, and nothing changes before the money is there.
 */
@Service
@Transactional
public class Changes {

    public enum Kind { SIZE, HOURS, EXTRA_LABOUR, LABOUR }
    public enum Reason { TOO_EXPENSIVE, NOT_NOW, NOT_CLEAR, ASKED_FOR_CASH, OTHER }

    private record Change(UUID id, UUID jobId, Kind kind, String sentBy, Integer sizeId, Integer hours, Integer labourKes, int dueKes, String reason,
                          String status, UUID chargeId, Instant answerBy) {
        boolean isWaiting() { return status.equals("OPEN") || status.equals("APPROVED"); }
    }
    private record Draft(Kind kind, Integer sizeId, Integer hours, Integer labourKes, int dueKes, String reason, UUID photoId, Duration time) {}

    private final JobAccess access;
    private final JobViews views;
    private final JobPhotos photos;
    private final WorkViews works;
    private final Charges charges;
    private final Settlements settlements;
    private final CallOut callOut;
    private final CaseQueue cases;
    private final JobMessages messages;
    private final Settings settings;
    private final JdbcClient db;
    private final Clock clock;

    Changes(JobAccess access, JobViews views, JobPhotos photos, WorkViews works, Charges charges, Settlements settlements, CallOut callOut, CaseQueue cases,
            JobMessages messages, Settings settings, JdbcClient db, Clock clock) {
        this.access = access;
        this.views = views;
        this.photos = photos;
        this.works = works;
        this.charges = charges;
        this.settlements = settlements;
        this.callOut = callOut;
        this.cases = cases;
        this.messages = messages;
        this.settings = settings;
        this.db = db;
        this.clock = clock;
    }

    // ---- sending

    public View send(UUID jobId, UserPrincipal person, Kind kind, Integer sizeId, Integer hours, Integer labour, String reason, byte[] photo) {
        Opened opened = access.lock(jobId, person, JobStep.SEND_CHANGE);
        Job job = opened.job();
        String why = reason == null || reason.isBlank() ? null : reason.strip();
        Optional<Change> open = waiting(jobId);
        if (open.isPresent()) {
            Change same = open.get();
            if (same.kind() == kind && same.sentBy().equals(opened.role().name()) && Objects.equals(same.sizeId(), sizeId)
                    && Objects.equals(same.hours(), hours) && (kind != Kind.EXTRA_LABOUR || Objects.equals(same.labourKes(), labour))) {
                return views.view(opened); // the same tap again
            }
            throw conflict("CHANGE_OPEN", "One change at a time. Finish or take back the open one first.");
        }
        PricingType fits = switch (kind) {
            case SIZE -> PricingType.FIXED;
            case HOURS -> PricingType.HOURLY;
            case EXTRA_LABOUR -> PricingType.QUOTE;
            case LABOUR -> null;
        };
        if (job.getPricingType() != fits) {
            throw ApiException.invalid("type", "This change does not fit this job.");
        }
        Duration time = Duration.ofMinutes(settings.get("change_pay_minutes"));
        Draft draft = switch (kind) {
            case SIZE -> size(opened, sizeId, why, photo, time);
            case HOURS -> hours(job, hours, why, time);
            default -> extraLabour(opened, labour, why, photo, time);
        };
        save(opened, draft);
        access.move(opened, JobStep.SEND_CHANGE, job.getStatus());
        String text = switch (kind) {
            case SIZE -> "The size is different: " + sizeName(sizeId) + ". "
                    + (draft.dueKes() > 0 ? "KES " + thousands(draft.dueKes()) + " more." : "KES " + thousands(-draft.dueKes()) + " goes back to the client.");
            case HOURS -> firstName(job.getProvider()) + " asks for " + hours(hours) + " more, KES " + thousands(draft.dueKes()) + ".";
            default -> firstName(job.getProvider()) + " asks for extra labour, KES " + thousands(draft.dueKes()) + ".";
        };
        if (opened.role() == Role.PROVIDER) {
            messages.sms(job.getClient(), text + " Open Zeidi to answer. Nothing changes before you agree.");
        } else {
            messages.sms(job.getProvider(), text + " Open Zeidi to answer. Nothing changes before you agree.");
        }
        return views.view(opened);
    }

    /** The difference between this provider's own prices. Whoever sends it never says an amount. */
    private Draft size(Opened opened, Integer sizeId, String why, byte[] photo, Duration time) {
        Job job = opened.job();
        if (sizeId == null || sizeId.equals(job.getSizeId())
                || db.sql("SELECT count(*) FROM service_sizes WHERE id = ? AND service_id = ? AND active").params(sizeId, job.getService().getId()).query(Integer.class).single() == 0) {
            throw ApiException.invalid("sizeId", "Choose the right size from the list.");
        }
        int price = db.sql("SELECT price_kes FROM provider_prices WHERE provider_id = ? AND service_id = ? AND size_id = ?")
                .params(job.getProvider().getId(), job.getService().getId(), sizeId).query(Integer.class).optional()
                .orElseThrow(() -> conflict("NO_PRICE", firstName(job.getProvider()) + " has no price for this size, so it cannot be charged."));
        int due = price - job.getPriceKes();
        if (due == 0) {
            throw ApiException.invalid("sizeId", "This size has the same price, so nothing changes.");
        }
        UUID proof = null;
        if (due > 0) {
            if (opened.role() == Role.CLIENT) {
                throw ApiException.invalid("sizeId", "You can only suggest a smaller size. The provider can say that it is bigger.");
            }
            int minutes = settings.get("size_change_minutes");
            if (clock.instant().isAfter(works.startedAt(job.getId()).plus(Duration.ofMinutes(minutes)))) {
                throw conflict("TOO_LATE", "\"Size is different\" is only possible in the first " + minutes + " minutes after arriving.");
            }
            proof = photo(opened, photo, "Add a photo that shows the size.");
        }
        return new Draft(Kind.SIZE, sizeId, null, null, due, why, proof, time);
    }

    private Draft hours(Job job, Integer hours, String why, Duration time) {
        int most = settings.get("longest_booking_hours");
        if (hours == null || hours < 1 || job.getHours() + hours > most) {
            throw ApiException.invalid("hours", "A job can be at most " + most + " hours in all. This one has " + job.getHours() + ".");
        }
        return new Draft(Kind.HOURS, null, hours, null, Math.multiplyExact(job.getUnitPriceKes(), hours), why, null, time);
    }

    private Draft extraLabour(Opened opened, Integer labour, String why, byte[] photo, Duration time) {
        UUID jobId = opened.job().getId();
        int first = db.sql("SELECT labour_kes FROM changes WHERE job_id = ? AND kind = 'LABOUR' AND status = 'PAID'").param(jobId).query(Integer.class).single();
        int before = db.sql("SELECT coalesce(sum(labour_kes), 0)::int FROM changes WHERE job_id = ? AND kind = 'EXTRA_LABOUR' AND status = 'PAID'").param(jobId)
                .query(Integer.class).single();
        int most = first * settings.get("extra_labour_percent") / 100 - before;
        if (labour == null || labour < 1 || labour > most) {
            throw ApiException.invalid("labour", most < 1 ? "No more extra labour is possible on this job." : "Extra labour can be KES " + thousands(most) + " at most.");
        }
        if (why == null) {
            throw ApiException.invalid("reason", "Write why more work is needed.");
        }
        return new Draft(Kind.EXTRA_LABOUR, null, null, labour, labour, why, photo(opened, photo, "Add a photo that shows why."), time);
    }

    private UUID photo(Opened opened, byte[] photo, String missing) {
        if (photo == null || photo.length == 0) {
            throw ApiException.invalid("file", missing);
        }
        return photos.addFor(opened, "CHANGE", photo);
    }

    /** The labour price after looking at the job (J14). It can be revised once, before the client answers. */
    public View quote(UUID jobId, UserPrincipal person, int labour, String note) {
        Opened opened = access.lock(jobId, person, JobStep.SEND_QUOTE);
        Job job = opened.job();
        Optional<Change> open = waiting(jobId);
        String why = note == null || note.isBlank() ? null : note.strip();
        if (open.isPresent() && open.get().labourKes() == labour && Objects.equals(open.get().reason(), why)) {
            return views.view(opened); // the same tap again
        }
        int most = settings.get("highest_labour_kes");
        if (labour < job.getPriceKes() || labour > most) {
            throw ApiException.invalid("labour", "The labour price can be from KES " + thousands(job.getPriceKes()) + " (your call-out fee, which is part of it) to KES "
                    + thousands(most) + ".");
        }
        if (open.isPresent()) {
            if (!open.get().status().equals("OPEN")) {
                throw conflict("ALREADY_APPROVED", "The client already agreed to your price, so it cannot change any more.");
            }
            if (db.sql("SELECT count(*) FROM changes WHERE job_id = ? AND status = 'REPLACED'").param(jobId).query(Integer.class).single() > 0) {
                throw conflict("REVISED_ONCE", "You already changed your price once. Wait for the client's answer.");
            }
            finish(open.get(), "REPLACED");
        }
        int due = labour - settlements.held(jobId);
        save(opened, new Draft(Kind.LABOUR, null, null, labour, due, why, null, Duration.ofMinutes(settings.get("quote_answer_minutes"))));
        cases.dropNoQuote(jobId);
        access.move(opened, JobStep.SEND_QUOTE, JobStatus.INSPECTING);
        messages.sms(job.getClient(), firstName(job.getProvider()) + " sent the price for the labour: KES " + thousands(labour) + ". You already paid KES "
                + thousands(job.getPriceKes()) + " of it. Open Zeidi to answer within " + settings.get("quote_answer_minutes") + " minutes.");
        return views.view(opened);
    }

    /** The provider cannot or will not give a price. An admin decides about the call-out fee. */
    public View leave(UUID jobId, UserPrincipal person, String text) {
        Opened opened = access.lock(jobId, person, JobStep.LEAVE_WITHOUT_QUOTE);
        Job job = opened.job();
        if (waiting(jobId).isPresent()) {
            throw conflict("CHANGE_OPEN", "Your price is with the client. Wait for the answer.");
        }
        cases.open(jobId, job.getProvider().getId(), CaseQueue.Kind.NO_QUOTE, null, clock.instant(), text.strip());
        access.move(opened, JobStep.LEAVE_WITHOUT_QUOTE, JobStatus.INSPECTING);
        messages.sms(job.getClient(), firstName(job.getProvider()) + " could not give you a price. Our team now decides about the call-out fee, and tells you by SMS.");
        return views.view(opened);
    }

    // ---- answering

    public View approve(UUID jobId, UserPrincipal person, UUID changeId) {
        Opened opened = access.lock(jobId, person);
        Change change = find(jobId, changeId);
        refuseOwn(opened, change);
        if (change.status().equals("APPROVED") || change.status().equals("PAID")) {
            return views.view(opened); // the same tap again
        }
        access.check(opened, change.kind() == Kind.LABOUR ? JobStep.DECLINE_QUOTE : JobStep.ANSWER_CHANGE);
        if (!change.status().equals("OPEN") || !clock.instant().isBefore(change.answerBy())) {
            throw gone();
        }
        if (change.dueKes() > 0) {
            // A quote has one time limit for answering and paying. A change gets its time to pay from here.
            Instant payBy = change.kind() == Kind.LABOUR ? change.answerBy() : clock.instant().plus(Duration.ofMinutes(settings.get("change_pay_minutes")));
            UUID charge = charges.open(jobId, change.kind().name(), change.dueKes(), payBy);
            db.sql("UPDATE changes SET status = 'APPROVED', charge_id = ?, answer_by = ? WHERE id = ?").params(charge, Timestamp.from(payBy), changeId).update();
        } else {
            if (change.dueKes() < 0) {
                settlements.refund(jobId, -change.dueKes(), "SMALLER_SIZE");
            }
            apply(JobAccess.asSystem(opened), change);
        }
        return views.view(opened);
    }

    /** M-Pesa confirmed the money for a change that still counts. Part of the same transaction. */
    public void paid(Opened system, UUID chargeId) {
        apply(system, db.sql("SELECT * FROM changes WHERE charge_id = ?").param(chargeId).query(Change.class).single());
    }

    private void apply(Opened system, Change change) {
        Job job = system.job();
        finish(change, "PAID");
        String what = switch (change.kind()) {
            case SIZE -> {
                job.setSizeId(change.sizeId());
                job.setPriceKes(job.getPriceKes() + change.dueKes());
                job.setUnitPriceKes(job.getPriceKes());
                yield "The size is now " + sizeName(change.sizeId()) + ".";
            }
            case HOURS -> {
                job.setHours(job.getHours() + change.hours());
                job.setPriceKes(job.getPriceKes() + change.dueKes());
                yield hours(change.hours()) + " more.";
            }
            case EXTRA_LABOUR -> {
                job.setLabourKes(job.getLabourKes() + change.labourKes());
                yield "Extra labour agreed.";
            }
            case LABOUR -> {
                job.setLabourKes(change.labourKes());
                yield "Your price was accepted.";
            }
        };
        access.move(system, JobStep.PAYMENT_CONFIRMED, JobStatus.IN_PROGRESS);
        if (change.dueKes() >= 0) {
            messages.sms(job.getProvider(), what + (change.dueKes() > 0 ? " " + firstName(job.getClient()) + " has paid, so you can start with it." : " You can start."));
        } else {
            messages.sms(job.getProvider(), what + " Both agreed.");
            messages.sms(job.getClient(), what + " KES " + thousands(-change.dueKes()) + " goes back to the phone that paid.");
        }
    }

    /** @param visitConfirmed only for a quote: the client says that the visit took place, so the provider gets the call-out fee now */
    public View decline(UUID jobId, UserPrincipal person, UUID changeId, Reason reason, boolean visitConfirmed) {
        Opened opened = access.lock(jobId, person);
        Change change = find(jobId, changeId);
        refuseOwn(opened, change);
        if (change.status().equals("DECLINED")) {
            return views.view(opened); // the same tap again
        }
        access.check(opened, change.kind() == Kind.LABOUR ? JobStep.DECLINE_QUOTE : JobStep.ANSWER_CHANGE);
        if (!change.isWaiting()) {
            throw gone();
        }
        Job job = opened.job();
        if (change.kind() == Kind.LABOUR) {
            if (reason == null) {
                throw ApiException.invalid("reason", "Tell us why you decline.");
            }
            db.sql("UPDATE changes SET decline_reason = ? WHERE id = ?").params(reason.name(), changeId).update();
            finish(change, "DECLINED");
            if (visitConfirmed) {
                callOut.keep(opened, JobStep.DECLINE_QUOTE);
            } else {
                callOut.wait(opened, JobStep.DECLINE_QUOTE);
            }
            messages.sms(job.getProvider(), firstName(job.getClient()) + " did not accept your price, so the visit ends here. The call-out fee of KES "
                    + thousands(job.getPriceKes()) + (visitConfirmed ? " is yours." : " follows after the client confirms the visit, or after our check."));
            if (reason == Reason.ASKED_FOR_CASH) {
                cases.open(jobId, job.getProvider().getId(), CaseQueue.Kind.CASH_REQUEST, null, clock.instant(), "The client says that the provider asked for cash.");
            }
            countDeclines(job);
        } else {
            finish(change, "DECLINED");
            charges.close(jobId);
            access.move(opened, JobStep.ANSWER_CHANGE, job.getStatus());
            var other = opened.role() == Role.CLIENT ? job.getProvider() : job.getClient();
            messages.sms(other, firstName(opened.role() == Role.CLIENT ? job.getClient() : job.getProvider()) + " did not agree to the change. "
                    + "Only what was booked and paid is done.");
        }
        return views.view(opened);
    }

    public View withdraw(UUID jobId, UserPrincipal person, UUID changeId) {
        Opened opened = access.lock(jobId, person);
        Change change = find(jobId, changeId);
        if (!change.sentBy().equals(opened.role().name()) || change.kind() == Kind.LABOUR) {
            throw JobRules.notNow();
        }
        if (change.status().equals("WITHDRAWN")) {
            return views.view(opened); // the same tap again
        }
        access.check(opened, JobStep.SEND_CHANGE);
        if (!change.status().equals("OPEN")) {
            throw gone();
        }
        finish(change, "WITHDRAWN");
        access.move(opened, JobStep.SEND_CHANGE, opened.job().getStatus());
        return views.view(opened);
    }

    /** Half or more of the last 10 quotes: one case, and nothing else happens by itself (A-03). */
    private void countDeclines(Job job) {
        UUID provider = job.getProvider().getId();
        List<String> last = db.sql("SELECT c.status FROM changes c JOIN jobs j ON j.id = c.job_id WHERE j.provider_id = ? AND c.kind = 'LABOUR' "
                + "AND c.status IN ('PAID', 'DECLINED', 'EXPIRED') ORDER BY c.sent_at DESC, c.id LIMIT 10").param(provider).query(String.class).list();
        long declined = last.stream().filter(status -> !status.equals("PAID")).count();
        if (last.size() >= 5 && declined * 100 >= (long) last.size() * settings.get("declined_quotes_percent")
                && db.sql("SELECT count(*) FROM cases WHERE provider_id = ? AND kind = 'MANY_DECLINES' AND status = 'OPEN'").param(provider).query(Integer.class).single() == 0) {
            cases.open(job.getId(), provider, CaseQueue.Kind.MANY_DECLINES, null, clock.instant(), declined + " of the last " + last.size() + " quotes were not accepted.");
        }
    }

    // ---- without an answer

    /** Called for changes that look late. Looks again under the lock. */
    public void timeIsUp(UUID jobId) {
        Opened opened = access.lockForSystem(jobId);
        Job job = opened.job();
        Change change = waiting(jobId).filter(waiting -> !clock.instant().isBefore(waiting.answerBy())).orElse(null);
        if (change == null || job.getStatus() != JobStatus.INSPECTING && job.getStatus() != JobStatus.IN_PROGRESS) return;
        if (access.paymentOnItsWay(jobId) && clock.instant().isBefore(change.answerBy().plus(JobAccess.WAIT_FOR_PAYMENT))) return;
        finish(change, "EXPIRED");
        if (change.kind() == Kind.LABOUR) {
            callOut.wait(opened, JobStep.TIME_IS_UP);
            messages.sms(job.getClient(), "The time to answer the price has passed, so the visit ends here. " + firstName(job.getProvider()) + " keeps the call-out fee of KES "
                    + thousands(job.getPriceKes()) + ". You pay nothing more.");
            messages.sms(job.getProvider(), "The client did not answer your price in time, so the visit ends here. The call-out fee follows after our check.");
            countDeclines(job);
        } else {
            charges.close(jobId);
            access.move(opened, JobStep.TIME_IS_UP, JobStatus.IN_PROGRESS);
            String text = "The change was not agreed and paid in time, so nothing changes. Only what was booked and paid is done.";
            messages.sms(job.getClient(), text);
            messages.sms(job.getProvider(), text);
        }
    }

    /** The job moves on without it. Money that still comes goes back in full. */
    public void close(UUID jobId, String status) {
        waiting(jobId).ifPresent(change -> finish(change, status));
        charges.close(jobId);
    }

    public boolean isOpen(UUID jobId) {
        return waiting(jobId).isPresent();
    }

    /** Then the client may also cancel. */
    public boolean biggerSizeOpen(UUID jobId) {
        return waiting(jobId).filter(change -> change.kind() == Kind.SIZE && change.dueKes() > 0).isPresent();
    }

    // ---- helpers

    private void save(Opened opened, Draft draft) {
        db.sql("INSERT INTO changes (job_id, kind, sent_by, size_id, hours, labour_kes, due_kes, reason, photo_id, status, sent_at, answer_by) "
                        + "VALUES (:job, :kind, :by, :size, :hours, :labour, :due, :reason, :photo, 'OPEN', :now, :until)")
                .param("job", opened.job().getId()).param("kind", draft.kind().name()).param("by", opened.role().name())
                .param("size", draft.sizeId(), Types.INTEGER).param("hours", draft.hours(), Types.INTEGER).param("labour", draft.labourKes(), Types.INTEGER)
                .param("due", draft.dueKes()).param("reason", draft.reason(), Types.VARCHAR).param("photo", draft.photoId(), Types.OTHER)
                .param("now", Timestamp.from(clock.instant())).param("until", Timestamp.from(clock.instant().plus(draft.time()))).update();
    }

    private void finish(Change change, String status) {
        db.sql("UPDATE changes SET status = :status, paid_at = CASE WHEN :status = 'PAID' THEN :now::timestamptz END WHERE id = :id")
                .param("status", status).param("now", Timestamp.from(clock.instant())).param("id", change.id()).update();
    }

    private static void refuseOwn(Opened opened, Change change) {
        if ((opened.role() != Role.CLIENT && opened.role() != Role.PROVIDER) || change.sentBy().equals(opened.role().name())) {
            throw JobRules.notNow(); // the other side answers
        }
    }

    private Optional<Change> waiting(UUID jobId) {
        return db.sql("SELECT * FROM changes WHERE job_id = ? AND status IN ('OPEN', 'APPROVED')").param(jobId).query(Change.class).optional();
    }

    private Change find(UUID jobId, UUID id) {
        return db.sql("SELECT * FROM changes WHERE id = ? AND job_id = ?").params(id, jobId).query(Change.class).optional()
                .orElseThrow(() -> new ResourceNotFoundException("Change", "id", id));
    }

    private String sizeName(Integer id) {
        return db.sql("SELECT name FROM service_sizes WHERE id = ?").param(id).query(String.class).single();
    }

    private static String hours(int hours) {
        return hours == 1 ? "1 hour" : hours + " hours";
    }

    private static ApiException gone() {
        return conflict("CHANGE_CLOSED", "This is no longer open. Open the job again to see where it is.");
    }

    private static ApiException conflict(String code, String message) {
        return new ApiException(HttpStatus.CONFLICT, code, message);
    }
}
