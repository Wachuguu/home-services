package com.tasker.job;

import com.tasker.catalogue.Catalogue;
import com.tasker.catalogue.Catalogue.PricingType;
import com.tasker.catalogue.Catalogue.Question;
import com.tasker.catalogue.Settings;
import com.tasker.exception.ApiException;
import com.tasker.exception.ResourceNotFoundException;
import com.tasker.job.JobAccess.Opened;
import com.tasker.job.JobRules.Role;
import com.tasker.job.JobViews.Choice;
import com.tasker.job.JobViews.View;
import com.tasker.model.*;
import com.tasker.payment.Charges;
import com.tasker.payment.Settlements;
import com.tasker.repository.ServiceCategoryRepository;
import com.tasker.repository.UserRepository;
import com.tasker.security.UserPrincipal;
import com.tasker.visit.OpenVisits;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.PrecisionModel;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

import static com.tasker.catalogue.Catalogue.thousands;
import static com.tasker.job.JobMessages.firstName;

/** From a request to an accepted job (J1 to J5, J7 and J32 in docs/FLOWS.md). */
@Service
@Transactional
public class Bookings {

    public record GivenAnswer(int questionId, String answer) {}
    public record Request(int serviceId, Integer sizeId, Integer hours, Double latitude, Double longitude, Integer areaId,
                          String estate, String landmark, String description, Instant startsAt, List<GivenAnswer> answers) {}
    /** Only what is not null changes. */
    public record Change(Integer sizeId, Instant startsAt, String description, String estate, String landmark) {}

    /** A payment sent just before the deadline may still arrive. Later money is refunded in full. */
    private static final Duration WAIT_FOR_PAYMENT = Duration.ofMinutes(3);
    private static final Duration FARTHEST = Duration.ofDays(90);

    private final JobAccess access;
    private final JobViews views;
    private final JobMessages messages;
    private final Charges charges;
    private final Settlements settlements;
    private final OpenVisits visits;
    private final Catalogue catalogue;
    private final Settings settings;
    private final UserRepository users;
    private final ServiceCategoryRepository services;
    private final ClientEvidence evidence;
    private final JdbcClient db;
    private final Clock clock;
    private final GeometryFactory geometry = new GeometryFactory(new PrecisionModel(), 4326);

    Bookings(JobAccess access, JobViews views, JobMessages messages, Charges charges, Settlements settlements, OpenVisits visits, Catalogue catalogue, Settings settings, UserRepository users,
             ServiceCategoryRepository services, ClientEvidence evidence, JdbcClient db, Clock clock) {
        this.access = access;
        this.views = views;
        this.messages = messages;
        this.charges = charges;
        this.settlements = settlements;
        this.visits = visits;
        this.catalogue = catalogue;
        this.settings = settings;
        this.users = users;
        this.services = services;
        this.evidence = evidence;
        this.db = db;
        this.clock = clock;
    }

    // ---- the request

    /** The same key and request give the first job again, also when both arrive at the same moment. */
    public View request(UserPrincipal person, String key, Request request) {
        String hash = hash(request);
        boolean first = db.sql("INSERT INTO idempotency_keys (person_id, key, request, at) VALUES (?, ?, ?, ?) ON CONFLICT DO NOTHING")
                .params(person.getId(), key, hash, now()).update() == 1;
        if (!first) {
            Map<String, Object> earlier = db.sql("SELECT request, job_id FROM idempotency_keys WHERE person_id = ? AND key = ?")
                    .params(person.getId(), key).query().singleRow();
            if (!hash.equals(earlier.get("request"))) {
                throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "KEY_ALREADY_USED", "This request changed on the way. Please try again.");
            }
            return views.view(access.view((UUID) earlier.get("job_id"), person));
        }
        Job job = create(person.getId(), request);
        db.sql("UPDATE idempotency_keys SET job_id = ? WHERE person_id = ? AND key = ?").params(job.getId(), person.getId(), key).update();
        return views.view(new Opened(job, Role.CLIENT, person.getId()));
    }

    private Job create(UUID clientId, Request request) {
        User client = users.findById(clientId).orElseThrow(() -> new ResourceNotFoundException("User", "id", clientId));
        if (client.getPhoneVerifiedAt() == null) {
            throw conflict("PHONE_NOT_VERIFIED", "Confirm your phone number first. We send you a code by SMS, only this once.");
        }
        ServiceCategory service = services.findByIdAndVisibleTrue(request.serviceId())
                .orElseThrow(() -> new ResourceNotFoundException("ServiceCategory", "id", request.serviceId()));
        PricingType type = service.getPricingType();
        checkSizeAndHours(service.getId(), type, request);
        checkTime(request.startsAt());
        if ((request.latitude() == null) != (request.longitude() == null)) {
            throw ApiException.invalid("latitude", "We could not read your location. Choose your area instead.");
        }
        int area = request.latitude() != null ? catalogue.requireServed(request.latitude(), request.longitude())
                : catalogue.requireArea(request.areaId());

        Job job = access.create(Job.builder().client(client).service(service).pricingType(type)
                .sizeId(request.sizeId()).hours(request.hours()).startsAt(request.startsAt())
                .description(ContactFilter.clean("description", request.description()))
                .location(request.latitude() == null ? null : geometry.createPoint(new Coordinate(request.longitude(), request.latitude())))
                .areaId(area).estate(ContactFilter.clean("estate", request.estate()))
                .landmark(ContactFilter.clean("landmark", request.landmark())).build(), clientId);
        saveAnswers(job, request.answers() == null ? List.of() : request.answers());
        return job;
    }

    private void checkSizeAndHours(int serviceId, PricingType type, Request request) {
        if (type == PricingType.FIXED ? request.sizeId() == null || !catalogue.hasSize(serviceId, request.sizeId()) : request.sizeId() != null) {
            throw ApiException.invalid("sizeId", "Choose a size from the list.");
        }
        int fewest = settings.get("shortest_booking_hours"), most = settings.get("longest_booking_hours");
        if (type == PricingType.HOURLY ? request.hours() == null || request.hours() < fewest || request.hours() > most : request.hours() != null) {
            throw ApiException.invalid("hours", "Choose from " + fewest + " to " + most + " hours.");
        }
    }

    private void checkTime(Instant startsAt) {
        if (!startsAt.isAfter(clock.instant()) || startsAt.isAfter(clock.instant().plus(FARTHEST))) {
            throw ApiException.invalid("startsAt", "Choose a time from now up to 90 days ahead.");
        }
    }

    private void saveAnswers(Job job, List<GivenAnswer> given) {
        for (Question question : catalogue.questions(job.getService().getId(), "FORM")) {
            String answer = given.stream().filter(a -> a.questionId() == question.id()).map(GivenAnswer::answer).findFirst().orElse(null);
            db.sql("INSERT INTO job_answers (job_id, question_id, question, answer) VALUES (?, ?, ?, ?)")
                    .params(job.getId(), question.id(), question.text(), checkAnswer("answers", question.text(), question.choices(), answer)).update();
        }
    }

    private static String checkAnswer(String field, String question, List<String> choices, String answer) {
        if (answer == null || answer.isBlank() || !choices.isEmpty() && !choices.contains(answer)) {
            throw ApiException.invalid(field, "Please answer: " + question);
        }
        return ContactFilter.clean(field, answer);
    }

    /** Details and time can change while nobody is being asked. */
    public View change(UUID jobId, UserPrincipal person, Change change) {
        Opened opened = access.lock(jobId, person, JobStep.CHOOSE_PROVIDER);
        refuseWhileAsking(jobId);
        Job job = opened.job();
        if (change.sizeId() != null) {
            if (job.getPricingType() != PricingType.FIXED || !catalogue.hasSize(job.getService().getId(), change.sizeId())) {
                throw ApiException.invalid("sizeId", "Choose a size from the list.");
            }
            job.setSizeId(change.sizeId());
        }
        if (change.startsAt() != null) {
            checkTime(change.startsAt());
            job.setStartsAt(change.startsAt());
        }
        if (change.description() != null) job.setDescription(ContactFilter.clean("description", change.description()));
        if (change.estate() != null) job.setEstate(ContactFilter.clean("estate", change.estate()));
        if (change.landmark() != null) job.setLandmark(ContactFilter.clean("landmark", change.landmark()));
        access.save(job);
        return views.view(opened);
    }

    // ---- looking

    public View get(UUID jobId, UserPrincipal person) {
        Opened opened = access.view(jobId, person);
        if (opened.role() == JobRules.Role.CLIENT) {
            evidence.clientOpened(jobId);
        }
        return views.view(opened);
    }

    /** My jobs, newest first: as the client, or as the provider who accepted. */
    @Transactional(readOnly = true)
    public List<View> mine(UserPrincipal person) {
        return each(person, "SELECT id FROM jobs WHERE client_id = :me OR provider_id = :me ORDER BY created_at DESC, id LIMIT 100");
    }

    /** Requests waiting for this provider's answer. */
    @Transactional(readOnly = true)
    public List<View> requests(UserPrincipal person) {
        return each(person, "SELECT job_id FROM job_invitations WHERE provider_id = :me AND status = 'WAITING' ORDER BY answer_by");
    }

    private List<View> each(UserPrincipal person, String ids) {
        return db.sql(ids).param("me", person.getId()).query(UUID.class).list().stream()
                .map(id -> views.view(access.view(id, person))).toList();
    }

    @Transactional(readOnly = true)
    public List<Choice> choices(UUID jobId, UserPrincipal person, Integer maxPrice, JobViews.Sort sort) {
        Opened opened = access.check(access.view(jobId, person), JobStep.CHOOSE_PROVIDER);
        return views.choices(opened.job(), maxPrice, sort);
    }

    // ---- choosing

    /** One provider at a time. The price the client saw must still be the price. */
    public View choose(UUID jobId, UserPrincipal person, UUID providerId, int shownPrice) {
        Opened opened = access.lock(jobId, person, JobStep.CHOOSE_PROVIDER);
        Job job = opened.job();
        Optional<UUID> asked = waiting(jobId);
        if (asked.isPresent() && asked.get().equals(providerId) && job.getPriceKes() == shownPrice) {
            return views.view(opened); // the same tap again
        }
        refuseWhileAsking(jobId);
        if (!job.getStartsAt().isAfter(clock.instant())) {
            throw conflict("NEW_TIME_NEEDED", "The time you chose has passed. Pick a new time first.");
        }
        Choice choice = views.choices(job, null, JobViews.Sort.PRICE).stream().filter(c -> c.providerId().equals(providerId)).findFirst()
                .orElseThrow(() -> conflict("PROVIDER_NOT_AVAILABLE", "This provider is not available for this job. Please choose another."));
        if (choice.priceKes() != shownPrice) {
            throw conflict("PRICE_CHANGED", choice.name() + "'s price is now KES " + thousands(choice.priceKes()) + ". Check it and choose again.");
        }
        job.setUnitPriceKes(choice.unitPriceKes());
        job.setPriceKes(choice.priceKes());
        job.setCommissionPercent(settings.get("commission_percent"));
        job.setLateCancelKes(settings.get("late_cancel_kes"));
        job.setLateCancelPercent(settings.get("late_cancel_percent"));
        int minutes = settings.get("answer_minutes");
        db.sql("INSERT INTO job_invitations (job_id, provider_id, status, asked_at, answer_by) VALUES (?, ?, 'WAITING', ?, ?)")
                .params(jobId, providerId, now(), in(minutes)).update();
        access.move(opened, JobStep.CHOOSE_PROVIDER, JobStatus.REQUESTED);
        messages.sms(users.findById(providerId).orElseThrow(), "New request: " + job.getService().getName() + ", KES "
                + thousands(choice.priceKes()) + ". Open Zeidi to answer within " + minutes + " minutes.");
        return views.view(opened);
    }

    public void withdrawRequest(UUID jobId, UserPrincipal person) {
        Opened opened = access.lock(jobId, person, JobStep.WITHDRAW_REQUEST);
        waiting(jobId).orElseThrow(JobRules::notNow);
        close(opened, "WITHDRAWN");
        access.move(opened, JobStep.WITHDRAW_REQUEST, JobStatus.REQUESTED);
    }

    // ---- the provider's answer

    public View accept(UUID jobId, UserPrincipal person) {
        Opened opened = access.lock(jobId, person);
        Job job = opened.job();
        if (opened.role() == Role.PROVIDER && job.getStatus() == JobStatus.ACCEPTED) {
            return views.view(opened); // the same tap again
        }
        access.check(opened, JobStep.ACCEPT);
        refuseWhenLate(job);
        User provider = users.findById(person.getId()).orElseThrow();
        db.sql("UPDATE job_invitations SET status = 'ACCEPTED' WHERE job_id = ? AND status = 'WAITING'").param(jobId).update();
        job.setProvider(provider);
        Instant payBy = in(settings.get("pay_minutes")).toInstant();
        job.setPayBy(payBy.isBefore(job.getStartsAt()) ? payBy : job.getStartsAt());
        access.move(opened, JobStep.ACCEPT, JobStatus.ACCEPTED);
        charges.openBooking(jobId, job.getPriceKes());
        messages.sms(job.getClient(), firstName(provider) + " accepted your request. Pay KES " + thousands(job.getPriceKes())
                + " in Zeidi within " + Math.ceilDiv(Duration.between(clock.instant(), job.getPayBy()).toSeconds(), 60) + " minutes to book.");
        return views.view(new Opened(job, Role.PROVIDER, person.getId()));
    }

    public void decline(UUID jobId, UserPrincipal person) {
        Opened opened = access.lock(jobId, person, JobStep.DECLINE);
        close(opened, "DECLINED");
        access.move(opened, JobStep.DECLINE, JobStatus.REQUESTED);
        messages.sms(opened.job().getClient(), firstName(users.findById(person.getId()).orElseThrow())
                + " cannot take your job. Open Zeidi to choose someone else. You have not paid anything.");
    }

    /** Also from a paid job. Then the client gets everything back. */
    public void withdraw(UUID jobId, UserPrincipal person) {
        Opened opened = access.lock(jobId, person, JobStep.WITHDRAW);
        String name = firstName(opened.job().getProvider());
        int back = release(opened, JobStep.WITHDRAW);
        messages.sms(opened.job().getClient(), name + " can no longer come. " + (back == 0 ? "You have not paid anything."
                : "KES " + thousands(back) + " goes back to the phone that paid.") + " Open Zeidi to choose someone else.");
    }

    /** Takes the provider off the job, so that the client can choose someone else. @return what the client gets back */
    public int release(Opened opened, JobStep step) {
        UUID jobId = opened.job().getId();
        int paid = settlements.held(jobId);
        settlements.refund(jobId, paid, step.name());
        close(opened, "RELEASED");
        access.move(opened, step, JobStatus.REQUESTED);
        return paid;
    }

    /** Before payment only. For a paid job see Cancellations. */
    public View cancel(UUID jobId, UserPrincipal person) {
        Opened opened = access.lock(jobId, person);
        Job job = opened.job();
        if (opened.role() == Role.CLIENT && job.getStatus() == JobStatus.CANCELLED) {
            return views.view(opened); // the same tap again
        }
        if (opened.role() == Role.ADMIN) {
            throw new org.springframework.security.access.AccessDeniedException("Admins cancel with a reason, elsewhere");
        }
        access.check(opened, JobStep.CANCEL);
        endUnpaid(opened);
        return views.view(opened);
    }

    public void endUnpaid(Opened opened) {
        Job job = opened.job();
        UUID jobId = job.getId();
        unpaidOnly(job);
        User provider = job.getProvider() != null ? job.getProvider() : waiting(jobId).flatMap(users::findById).orElse(null);
        close(opened, job.getProvider() != null ? "RELEASED" : "WITHDRAWN");
        access.move(opened, JobStep.CANCEL, JobStatus.CANCELLED);
        if (provider != null) {
            messages.push(provider, jobId, "Request cancelled", "The " + job.getService().getName() + " request was cancelled.");
        }
    }

    // ---- ready-made questions

    public View ask(UUID jobId, UserPrincipal person, int questionId) {
        Opened opened = access.lock(jobId, person, JobStep.ASK_QUESTION);
        Job job = opened.job();
        refuseWhenLate(job);
        if (openQuestion(jobId).isPresent()) {
            throw conflict("QUESTION_OPEN", "Wait for the answer to your last question.");
        }
        Question question = views.canAsk(job).stream().filter(q -> q.id() == questionId).findFirst()
                .orElseThrow(() -> ApiException.invalid("questionId", "Choose a question from the list."));
        db.sql("INSERT INTO job_questions (job_id, question_id, asked_by, question, choices, asked_at) VALUES (?, ?, ?, ?, ?, ?)")
                .params(jobId, question.id(), person.getId(), question.text(),
                        question.choices().isEmpty() ? null : question.choices().toArray(String[]::new), now()).update();
        db.sql("UPDATE job_invitations SET answer_by = ?, restarted = true WHERE job_id = ? AND status = 'WAITING' AND NOT restarted")
                .params(in(settings.get("answer_minutes")), jobId).update();
        access.move(opened, JobStep.ASK_QUESTION, JobStatus.REQUESTED);
        messages.push(job.getClient(), jobId, "A question about your job", question.text());
        return views.view(opened);
    }

    public View answer(UUID jobId, UserPrincipal person, UUID questionId, String answer) {
        Opened opened = access.lock(jobId, person, JobStep.ANSWER_QUESTION);
        if (!openQuestion(jobId).equals(Optional.of(questionId))) {
            throw JobRules.notNow();
        }
        var question = db.sql("SELECT question, choices FROM job_questions WHERE id = ?").param(questionId)
                .query((row, n) -> new Question(0, row.getString(1), JobViews.list(row.getArray(2)))).single();
        db.sql("UPDATE job_questions SET answer = ? WHERE id = ?")
                .params(checkAnswer("answer", question.text(), question.choices(), answer), questionId).update();
        access.move(opened, JobStep.ANSWER_QUESTION, JobStatus.REQUESTED);
        waiting(jobId).flatMap(users::findById).ifPresent(provider ->
                messages.push(provider, jobId, "The client answered", "Open the request to see the answer."));
        return views.view(opened);
    }

    // ---- deadlines

    /** Called for jobs that look late. Looks again under the lock, because someone may have just acted. */
    public void timeIsUp(UUID jobId) {
        Opened opened = access.lockForSystem(jobId);
        Job job = opened.job();
        Optional<User> asked = waiting(jobId).flatMap(users::findById);
        if (job.getStatus() == JobStatus.ACCEPTED && !clock.instant().isBefore(job.getPayBy())) {
            if (access.paymentOnItsWay(jobId) && clock.instant().isBefore(job.getPayBy().plus(WAIT_FOR_PAYMENT))) return;
            User provider = job.getProvider();
            close(opened, "RELEASED");
            access.move(opened, JobStep.TIME_IS_UP, JobStatus.REQUESTED);
            messages.sms(job.getClient(), "Your " + job.getService().getName() + " request was not paid in time, so " + firstName(provider)
                    + " is free again. Open Zeidi to choose again.");
            messages.push(provider, jobId, "Not booked", "The client did not pay in time. You are free for other jobs.");
        } else if (job.getStatus() == JobStatus.REQUESTED && asked.isPresent() && isLate(jobId)) {
            close(opened, "EXPIRED");
            access.move(opened, JobStep.TIME_IS_UP, JobStatus.REQUESTED);
            messages.sms(job.getClient(), firstName(asked.get()) + " did not answer in time. Open Zeidi to choose someone else. You have not paid anything.");
        } else if (job.getStatus() == JobStatus.REQUESTED && asked.isEmpty()
                && !clock.instant().isBefore(job.getLastActivityAt().plus(Duration.ofDays(settings.get("inactive_request_days"))))) {
            access.move(opened, JobStep.TIME_IS_UP, JobStatus.CANCELLED);
        }
    }

    // ---- helpers

    /** Ends the open invitation and frees the job for another provider. */
    private void close(Opened opened, String result) {
        Job job = opened.job();
        db.sql("UPDATE job_invitations SET status = ? WHERE job_id = ? AND status IN ('WAITING', 'ACCEPTED')").params(result, job.getId()).update();
        // An open question belonged to that provider.
        db.sql("DELETE FROM job_questions WHERE job_id = ? AND answer IS NULL").param(job.getId()).update();
        charges.close(job.getId());
        visits.close(job.getId());
        job.setProvider(null);
        job.setUnitPriceKes(null);
        job.setPriceKes(null);
        job.setCommissionPercent(null);
        job.setLateCancelKes(null);
        job.setLateCancelPercent(null);
        job.setPayBy(null);
    }

    private Optional<UUID> waiting(UUID jobId) {
        return db.sql("SELECT provider_id FROM job_invitations WHERE job_id = ? AND status = 'WAITING'").param(jobId).query(UUID.class).optional();
    }

    private Optional<UUID> openQuestion(UUID jobId) {
        return db.sql("SELECT id FROM job_questions WHERE job_id = ? AND answer IS NULL").param(jobId).query(UUID.class).optional();
    }

    private boolean isLate(UUID jobId) {
        return db.sql("SELECT count(*) FROM job_invitations WHERE job_id = ? AND status = 'WAITING' AND answer_by <= ?")
                .params(jobId, now()).query(Integer.class).single() > 0;
    }

    private void refuseWhenLate(Job job) {
        if (isLate(job.getId()) || !job.getStartsAt().isAfter(clock.instant())) {
            throw conflict("REQUEST_EXPIRED", "This request has ended, because the time to answer has passed.");
        }
    }

    private void refuseWhileAsking(UUID jobId) {
        if (waiting(jobId).isPresent()) {
            throw conflict("ALREADY_ASKED", "You already asked a provider. Wait for the answer, or take the request back first.");
        }
    }

    private static void unpaidOnly(Job job) {
        if (job.getStatus() != JobStatus.REQUESTED && job.getStatus() != JobStatus.ACCEPTED) {
            throw JobRules.notNow();
        }
    }

    private Timestamp now() {
        return Timestamp.from(clock.instant());
    }

    private Timestamp in(int minutes) {
        return Timestamp.from(clock.instant().plus(Duration.ofMinutes(minutes)));
    }

    private static ApiException conflict(String code, String message) {
        return new ApiException(HttpStatus.CONFLICT, code, message);
    }

    private static String hash(Request request) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(request.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
