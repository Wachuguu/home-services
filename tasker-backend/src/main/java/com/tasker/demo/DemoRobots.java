package com.tasker.demo;

import com.tasker.catalogue.Catalogue;
import com.tasker.job.Bookings;
import com.tasker.model.JobStatus;
import com.tasker.model.UserRole;
import com.tasker.payment.Payments;
import com.tasker.security.UserPrincipal;
import com.tasker.visit.Places.Location;
import com.tasker.visit.Visits;
import com.tasker.work.Changes;
import com.tasker.work.Confirming;
import com.tasker.work.Finishing;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The pretend client and the pretend workers. A few seconds after the visitor's step they take the next one,
 * through the same code as real people, so every rule still counts.
 */
@Component
@Profile("demo")
public class DemoRobots {

    private static final Logger log = LoggerFactory.getLogger(DemoRobots.class);
    private static final Location AT_THE_DOOR = new Location(-1.3958, 36.762, 10.0);
    private static final int JOBS_FOR_ONE_WORKER = 20;

    private record Waiting(UUID id, JobStatus status, UUID client, UUID provider, boolean asked, boolean clientIsVisitor, Timestamp lastActivityAt) {}
    private record Offer(int serviceId, Integer sizeId, int priceKes, boolean hourly) {}

    private final Bookings bookings;
    private final Payments payments;
    private final Visits visits;
    private final Changes changes;
    private final Finishing finishing;
    private final Confirming confirming;
    private final Catalogue catalogue;
    private final DemoSms sms;
    private final JdbcClient db;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final int seconds;
    private final Set<UUID> codeTold = ConcurrentHashMap.newKeySet();

    DemoRobots(Bookings bookings, Payments payments, Visits visits, Changes changes, Finishing finishing, Confirming confirming, Catalogue catalogue,
               DemoSms sms, JdbcClient db, TransactionTemplate tx, Clock clock, @Value("${app.demo.seconds}") int seconds) {
        this.bookings = bookings;
        this.payments = payments;
        this.visits = visits;
        this.changes = changes;
        this.finishing = finishing;
        this.confirming = confirming;
        this.catalogue = catalogue;
        this.sms = sms;
        this.db = db;
        this.tx = tx;
        this.clock = clock;
        this.seconds = seconds;
    }

    @Scheduled(fixedDelay = 1_500, initialDelay = 3_000)
    void round() {
        List<Waiting> jobs = db.sql("SELECT j.id, j.status, j.client_id AS client, coalesce(j.provider_id, i.provider_id) AS provider, i.id IS NOT NULL AS asked, "
                        + "EXISTS (SELECT 1 FROM demo_visitors v WHERE v.user_id = j.client_id) AS client_is_visitor, j.last_activity_at "
                        + "FROM jobs j LEFT JOIN job_invitations i ON i.job_id = j.id AND i.status = 'WAITING' "
                        + "WHERE j.status IN ('REQUESTED', 'ACCEPTED', 'BOOKED', 'ON_THE_WAY', 'IN_PROGRESS', 'AWAITING_CONFIRMATION') "
                        + "AND j.last_activity_at <= ? ORDER BY j.last_activity_at DESC LIMIT 200")
                .param(ago(seconds)).query(Waiting.class).list();
        for (Waiting job : jobs) {
            quietly(() -> { if (job.clientIsVisitor()) asWorker(job); else asClient(job); });
        }
        workersWithoutAJob().forEach(worker -> quietly(() -> askWorker(worker)));
    }

    /** One job that goes wrong never stops the others. For example, the visitor was a moment faster. */
    private void quietly(Runnable step) {
        try {
            step.run();
        } catch (RuntimeException e) {
            log.info("A pretend person could not go on: {}", e.toString());
        }
    }

    // ---- the pretend worker

    private void asWorker(Waiting job) {
        if (job.provider() == null) return; // the visitor is still choosing
        UserPrincipal me = new UserPrincipal(job.provider(), UserRole.PROVIDER, null);
        switch (job.status()) {
            case REQUESTED -> bookings.accept(job.id(), me);
            case BOOKED -> {
                if (!waited(job, 2)) return; // time to read "Paid"
                // Nobody waits until tomorrow in a demo.
                db.sql("UPDATE jobs SET starts_at = ? WHERE id = ? AND status = 'BOOKED'")
                        .params(Timestamp.from(clock.instant().plus(Duration.ofMinutes(5))), job.id()).update();
                visits.setOff(job.id(), me, AT_THE_DOOR);
            }
            case ON_THE_WAY -> {
                if (!waited(job, 5)) return; // time to see the start code
                visits.arrive(job.id(), me, visits.code(job.id(), new UserPrincipal(job.client(), UserRole.CLIENT, null)), AT_THE_DOOR, false);
            }
            case IN_PROGRESS -> {
                Optional<UUID> change = openChange(job.id());
                if (change.isPresent()) changes.approve(job.id(), me, change.get());
                else if (waited(job, 3)) finishing.finish(job.id(), me, null);
            }
            default -> { } // the visitor's turn
        }
    }

    // ---- the pretend client

    private void asClient(Waiting job) {
        UserPrincipal me = new UserPrincipal(job.client(), UserRole.CLIENT, null);
        switch (job.status()) {
            case REQUESTED -> {
                if (job.asked()) answerQuestion(job, me);
                else bookings.cancel(job.id(), me); // the visitor said no
            }
            case ACCEPTED -> pay(job, me);
            case ON_THE_WAY -> {
                if (codeTold.add(job.id())) {
                    String phone = db.sql("SELECT phone_number FROM users WHERE id = ?").param(job.provider()).query(String.class).single();
                    sms.send(phone, "The client says: my start code is " + visits.code(job.id(), me));
                }
            }
            case IN_PROGRESS -> {
                openChange(job.id()).ifPresent(change -> changes.approve(job.id(), me, change));
                pay(job, me);
            }
            case AWAITING_CONFIRMATION -> {
                if (waited(job, 2)) confirming.confirm(job.id(), me);
            }
            default -> { }
        }
    }

    private void answerQuestion(Waiting job, UserPrincipal me) {
        db.sql("SELECT id, coalesce(choices[1], 'Yes') AS answer FROM job_questions WHERE job_id = ? AND answer IS NULL").param(job.id())
                .query((row, n) -> bookings.answer(job.id(), me, row.getObject("id", UUID.class), row.getString("answer"))).optional();
    }

    private void pay(Waiting job, UserPrincipal me) {
        UUID charge = payments.overview(job.id(), me).chargeId();
        if (charge == null) return;
        String phone = db.sql("SELECT phone_number FROM users WHERE id = ?").param(job.client()).query(String.class).single();
        payments.ask(job.id(), me, "demo " + charge, charge, phone);
    }

    // ---- new work for a visitor who tries as a worker

    private List<UUID> workersWithoutAJob() {
        return db.sql("SELECT u.id FROM demo_visitors v JOIN users u ON u.id = v.user_id WHERE u.role = 'PROVIDER' AND u.is_available AND u.created_at <= :ago "
                        + "AND NOT EXISTS (SELECT 1 FROM job_invitations i JOIN jobs j ON j.id = i.job_id WHERE i.provider_id = u.id "
                        + "AND (j.status NOT IN ('COMPLETED', 'CANCELLED') OR j.last_activity_at > :pause)) "
                        + "AND (SELECT count(*) FROM job_invitations i WHERE i.provider_id = u.id) < :most LIMIT 50")
                .param("ago", ago(seconds)).param("pause", ago(seconds * 5)).param("most", JOBS_FOR_ONE_WORKER).query(UUID.class).list();
    }

    private void askWorker(UUID worker) {
        tx.executeWithoutResult(t -> {
            // Only inside this transaction the worker can be found (db/demo).
            db.sql("SELECT set_config('demo.worker', ?, true)").param(worker.toString()).query(String.class).single();
            Offer offer = db.sql("SELECT o.service_id, o.size_id, o.price_kes, s.pricing_type = 'HOURLY' AS hourly FROM offers o JOIN services s ON s.id = o.service_id "
                    + "WHERE o.provider_id = ? AND s.pricing_type <> 'QUOTE' ORDER BY random() LIMIT 1").param(worker).query(Offer.class).optional().orElse(null);
            if (offer == null) return; // no prices, no work
            UserPrincipal me = new UserPrincipal(db.sql("SELECT id FROM users WHERE role = 'CLIENT' AND phone_number LIKE '+254199000%' "
                    + "AND id NOT IN (SELECT user_id FROM demo_visitors) ORDER BY random() LIMIT 1").query(UUID.class).single(), UserRole.CLIENT, null);
            Integer hours = offer.hourly() ? 3 : null;
            List<Bookings.GivenAnswer> answers = catalogue.questions(offer.serviceId(), "FORM").stream()
                    .map(question -> new Bookings.GivenAnswer(question.id(), question.choices().isEmpty() ? "Yes" : question.choices().getFirst())).toList();
            UUID job = bookings.request(me, UUID.randomUUID().toString(), new Bookings.Request(offer.serviceId(), offer.sizeId(), hours, AT_THE_DOOR.latitude(),
                    AT_THE_DOOR.longitude(), null, "Olekasasi", "Blue gate near the shop", "A pretend job for the demo",
                    clock.instant().plus(Duration.ofMinutes(75)), answers)).id();
            bookings.choose(job, me, worker, offer.priceKes() * (hours == null ? 1 : hours));
        });
    }

    // ---- helpers

    private Optional<UUID> openChange(UUID job) {
        return db.sql("SELECT id FROM changes WHERE job_id = ? AND status = 'OPEN'").param(job).query(UUID.class).optional();
    }

    private boolean waited(Waiting job, int times) {
        return !job.lastActivityAt().after(ago(seconds * times));
    }

    private Timestamp ago(int time) {
        return Timestamp.from(clock.instant().minusSeconds(time));
    }
}
