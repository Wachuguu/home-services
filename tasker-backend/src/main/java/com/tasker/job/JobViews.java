package com.tasker.job;

import com.tasker.catalogue.Catalogue;
import com.tasker.catalogue.Catalogue.PricingType;
import com.tasker.catalogue.Catalogue.Question;
import com.tasker.catalogue.Settings;
import com.tasker.job.JobAccess.Opened;
import com.tasker.job.JobRules.Role;
import com.tasker.model.Job;
import com.tasker.model.JobStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.sql.Array;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

/** What each person may see of a job. Phone numbers and exact places are never here: they come after payment. */
@Component
public class JobViews {

    /**
     * @param priceKes  the whole price, or the call-out fee on a quote job
     * @param youGetKes for the provider: after our commission
     * @param estate    client and admin only, like the landmark
     * @param steps     what this person can do now
     * @param canAsk    ready-made questions, only for the provider being asked
     */
    public record View(UUID id, JobStatus status, int serviceId, String service, String iconName, PricingType pricingType,
                       String size, Integer hours, Instant startsAt, String description, List<Answer> answers,
                       String area, String estate, String landmark, Integer distanceKm,
                       Person client, Provider provider, Integer unitPriceKes, Integer priceKes, Integer youGetKes,
                       Invitation invitation, Instant payBy, List<Asked> questions, List<Question> canAsk,
                       Set<JobStep> steps, List<UUID> photos, Visit visit, WorkViews.Work work, Problem problem, boolean canSayUnsafe, boolean frozen, Instant createdAt) {}
    /**
     * A reported problem, or a payout that our team checks with both sides.
     * @param kind          the quick choice (docs/API.md). UNSAFE is only ever shown to the client and admins
     * @param reason        what was reported. Empty when only the payout is checked
     * @param evidenceUntil until when both sides can add something
     * @param mine          what this person sent
     * @param theirs        for the provider: the client's words and photos. The provider's own go only to our team
     * @param decision      empty until our team decided
     */
    public record Problem(String kind, String reason, Instant evidenceUntil, Instant decideBy, List<Told> mine, List<Told> theirs, Decision decision) {}
    public record Told(String text, UUID photoId, Instant at) {}
    public record Decision(int refundKes, String reason, Instant at) {}
    /**
     * The latest visit of a paid job. Never contains the code.
     * @param noShowFrom      when the client can report that nobody came
     * @param codeLocked      too many wrong codes, so an admin must make a new one
     * @param needsPhoto      for the provider: the phone gave no location at the door
     */
    public record Visit(Instant setOffFrom, Instant noShowFrom, Instant setOffAt, Instant arrivedAt, boolean codeLocked, boolean needsPhoto, Absence absence) {}
    /**
     * "Client not available". Both sides see where it stands.
     * @param submitFrom the wait is over
     * @param answerBy   until when the client can answer. Empty before the report was sent
     */
    public record Absence(Instant openedAt, boolean callTapped, Instant submitFrom, Instant submittedAt, Instant answerBy, boolean answered) {}
    public record Answer(String question, String answer) {}
    public record Person(UUID id, String name) {}
    public record Provider(UUID id, String name, String photoUrl, BigDecimal rating, int reviews) {}
    public record Invitation(UUID providerId, String providerName, Instant answerBy) {}
    public record Asked(UUID id, String question, List<String> choices, String answer) {}
    /** One line in the list to choose from. {@code distanceKm} is rounded up, and empty when unknown. */
    public record Choice(UUID providerId, String name, String photoUrl, BigDecimal rating, int reviews, Integer distanceKm,
                         int unitPriceKes, int priceKes) {}

    public enum Sort { PRICE, RATING, DISTANCE }

    private static final String ABOUT_KM = "CASE WHEN ST_Distance(u.location, j.location) IS NOT NULL "
            + "THEN greatest(1, ceil(ST_Distance(u.location, j.location) / 1000))::int END";

    private final JdbcClient db;
    private final Catalogue catalogue;
    private final JobPhotos photos;
    private final WorkViews works;
    private final Settings settings;
    private final Clock clock;

    JobViews(JdbcClient db, Catalogue catalogue, JobPhotos photos, WorkViews works, Settings settings, Clock clock) {
        this.works = works;
        this.settings = settings;
        this.clock = clock;
        this.photos = photos;
        this.db = db;
        this.catalogue = catalogue;
    }

    public View view(Opened opened) {
        Job job = opened.job();
        Role role = opened.role();
        boolean worker = role == Role.PROVIDER || role == Role.ASKED;
        Invitation invitation = db.sql("SELECT i.provider_id, split_part(u.full_name, ' ', 1) AS provider_name, i.answer_by "
                        + "FROM job_invitations i JOIN users u ON u.id = i.provider_id WHERE i.job_id = ? AND i.status = 'WAITING'")
                .param(job.getId()).query((row, n) -> new Invitation(row.getObject(1, UUID.class), row.getString(2), row.getTimestamp(3).toInstant()))
                .optional().orElse(null);
        List<Asked> questions = db.sql("SELECT id, question, choices, answer FROM job_questions WHERE job_id = ? ORDER BY asked_at").param(job.getId())
                .query((row, n) -> new Asked(row.getObject(1, UUID.class), row.getString(2), list(row.getArray(3)), row.getString(4))).list();
        Integer distance = !worker ? null : db.sql("SELECT " + ABOUT_KM + " FROM jobs j, users u WHERE j.id = ? AND u.id = ? "
                        + "AND j.location IS NOT NULL AND u.location IS NOT NULL")
                .params(job.getId(), opened.personId()).query(Integer.class).optional().orElse(null);
        Integer price = job.getPriceKes();
        Visit visit = role == Role.ASKED ? null : visit(job, role);
        WorkViews.Work work = role == Role.ASKED ? null : works.of(job, role);
        return new View(job.getId(), job.getStatus(), job.getService().getId(), job.getService().getName(), job.getService().getIconName(),
                job.getPricingType(), size(job.getSizeId()), job.getHours(), job.getStartsAt(), job.getDescription(),
                db.sql("SELECT question, answer FROM job_answers WHERE job_id = ? ORDER BY question_id").param(job.getId()).query(Answer.class).list(),
                db.sql("SELECT name FROM areas WHERE id = ?").param(job.getAreaId()).query(String.class).single(),
                worker ? null : job.getEstate(), worker ? null : job.getLandmark(), distance,
                worker ? null : new Person(job.getClient().getId(), job.getClient().getFullName()),
                job.getProvider() == null ? null : new Provider(job.getProvider().getId(), job.getProvider().getFullName(),
                        job.getProvider().getProfileImageUrl(), job.getProvider().getRating(), job.getProvider().getTotalReviews()),
                job.getUnitPriceKes(), price,
                worker && price != null ? works.youGet(job) : null,
                invitation, job.getPayBy(), questions, role == Role.ASKED ? canAsk(job) : List.of(),
                works.possible(steps(job, role, invitation, questions, visit), job, role, visit, work), photos.visibleTo(opened), visit, work, role == Role.ASKED ? null : problem(job, opened.personId(), role), role == Role.CLIENT && canSayUnsafe(job), job.getFrozenAt() != null, job.getCreatedAt());
    }

    /** From the paid booking on, also long after it. */
    public static boolean canSayUnsafe(Job job) {
        return job.getProvider() != null && job.getStatus() != JobStatus.REQUESTED && job.getStatus() != JobStatus.ACCEPTED;
    }

    /** A safety report must never reach the provider, not even its existence (A-30). */
    private Problem problem(Job job, UUID person, Role role) {
        return db.sql("SELECT * FROM cases WHERE job_id = :job AND (:all OR kind <> 'SAFETY') AND (evidence_until IS NOT NULL AND (status = 'OPEN' OR outcome <> 'NOTED') OR kind = 'HELD_PAYOUT' AND outcome IS NOT NULL) "
                        + "ORDER BY opened_at DESC, (kind = 'SAFETY') DESC, status DESC LIMIT 1").param("job", job.getId()).param("all", role != Role.PROVIDER)
                .query((row, n) -> new Problem(row.getString("problem"), row.getString("note"), instant(row.getTimestamp("evidence_until")), instant(row.getTimestamp("decide_by")),
                        db.sql("SELECT text, photo_id, at FROM case_evidence WHERE case_id = ? AND person_id = ? ORDER BY at, id")
                                .params(row.getObject("id", UUID.class), person).query(Told.class).list(),
                        role != Role.PROVIDER ? List.of() : db.sql("SELECT text, photo_id, at FROM case_evidence WHERE case_id = ? AND role = 'CLIENT' ORDER BY at, id")
                                .param(row.getObject("id", UUID.class)).query(Told.class).list(),
                        row.getString("outcome") == null ? null : new Decision(row.getInt("refund_kes"), row.getString("decision"), instant(row.getTimestamp("closed_at")))))
                .optional().orElse(null);
    }

    private Visit visit(Job job, Role role) {
        return db.sql("SELECT set_off_at, arrived_at, wrong_tries FROM visits WHERE job_id = ? AND closed_at IS NULL ORDER BY created_at DESC LIMIT 1")
                .param(job.getId()).query((row, n) -> new Visit(job.getStartsAt().minus(Duration.ofMinutes(settings.get("set_off_before_minutes"))),
                        job.getStartsAt().plus(Duration.ofMinutes(settings.get("no_show_after_minutes"))),
                        instant(row.getTimestamp(1)), instant(row.getTimestamp(2)), row.getInt(3) >= settings.get("wrong_start_codes"),
                        role == Role.PROVIDER && photos.needsWorkArea(job), absence(job))).optional().orElse(null);
    }

    private Absence absence(Job job) {
        return db.sql("SELECT r.opened_at, r.call_tapped_at, r.submitted_at, r.answered_at FROM absence_reports r JOIN visits v ON v.id = r.visit_id JOIN jobs j ON j.id = v.job_id "
                        + "WHERE v.job_id = ? AND v.arrived_at IS NULL AND (v.closed_at IS NULL OR j.status = 'AWAITING_CONFIRMATION')").param(job.getId())
                .query((row, n) -> new Absence(instant(row.getTimestamp(1)), row.getTimestamp(2) != null,
                        instant(row.getTimestamp(1)).plus(Duration.ofMinutes(settings.get("client_absent_wait_minutes"))), instant(row.getTimestamp(3)),
                        row.getTimestamp(3) == null ? null : instant(row.getTimestamp(3)).plus(Duration.ofHours(settings.get("client_absent_answer_hours"))),
                        row.getTimestamp(4) != null)).optional().orElse(null);
    }

    private static Instant instant(java.sql.Timestamp time) {
        return time == null ? null : time.toInstant();
    }

    /** The ready-made questions for this service that were not asked yet. */
    List<Question> canAsk(Job job) {
        List<Integer> asked = db.sql("SELECT question_id FROM job_questions WHERE job_id = ?").param(job.getId()).query(Integer.class).list();
        return catalogue.questions(job.getService().getId(), "PROVIDER").stream().filter(question -> !asked.contains(question.id())).toList();
    }

    List<Choice> choices(Job job, Integer maxPrice, Sort sort) {
        String order = switch (sort) {
            case PRICE -> "price_kes, u.rating DESC";
            case RATING -> "u.rating DESC, price_kes";
            case DISTANCE -> "distance_km NULLS LAST, price_kes";
        };
        return db.sql("SELECT o.provider_id, split_part(u.full_name, ' ', 1) AS name, u.profile_image_url AS photo_url, u.rating, "
                        + "u.total_reviews AS reviews, " + ABOUT_KM + " AS distance_km, o.price_kes AS unit_price_kes, "
                        + "o.price_kes * coalesce(j.hours, 1) AS price_kes "
                        + "FROM jobs j JOIN offers o ON o.service_id = j.category_id AND o.size_id IS NOT DISTINCT FROM j.size_id "
                        + "JOIN users u ON u.id = o.provider_id "
                        + "WHERE j.id = :job AND (:max::int IS NULL OR o.price_kes * coalesce(j.hours, 1) <= :max) "
                        // Someone who said no to this job is not offered for it again.
                        + "AND NOT EXISTS (SELECT 1 FROM job_invitations i WHERE i.job_id = j.id AND i.provider_id = u.id AND i.status = 'DECLINED') "
                        + "ORDER BY " + order + ", u.id LIMIT 50")
                .param("job", job.getId()).param("max", maxPrice, java.sql.Types.INTEGER).query(Choice.class).list();
    }

    private String size(Integer id) {
        return id == null ? null : db.sql("SELECT name FROM service_sizes WHERE id = ?").param(id).query(String.class).single();
    }

    private Set<JobStep> steps(Job job, Role role, Invitation waiting, List<Asked> questions, Visit visit) {
        Set<JobStep> steps = EnumSet.noneOf(JobStep.class);
        for (JobStep step : JobStep.values()) {
            if (!JobRules.next(job.getStatus(), step, role, job.getPricingType()).isEmpty()) {
                steps.add(step);
            }
        }
        steps.remove(waiting == null ? JobStep.WITHDRAW_REQUEST : JobStep.CHOOSE_PROVIDER);
        if (questions.stream().noneMatch(question -> question.answer() == null)) {
            steps.remove(JobStep.ANSWER_QUESTION);
        }
        if (visit != null && clock.instant().isBefore(visit.setOffFrom())) {
            steps.remove(JobStep.SET_OFF);
        }
        if (visit != null && clock.instant().isBefore(visit.noShowFrom())) {
            steps.remove(JobStep.NO_SHOW);
        }
        if (clock.instant().isBefore(job.getStartsAt())) {
            steps.remove(JobStep.CLIENT_NOT_AVAILABLE);
        }
        return steps;
    }

    static List<String> list(Array array) throws SQLException {
        return array == null ? List.of() : List.of((String[]) array.getArray());
    }
}
