package com.tasker.visit;

import com.tasker.catalogue.Settings;
import com.tasker.exception.ApiException;
import com.tasker.sms.SmsOutbox;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.util.UUID;

/** Every minute: paid jobs where nobody arrived, and large admin decisions that waited long enough. */
@Component
public class VisitDeadlines {

    private static final Logger log = LoggerFactory.getLogger(VisitDeadlines.class);

    private final Cancellations cancellations;
    private final Cases cases;
    private final SmsOutbox sms;
    private final Settings settings;
    private final JdbcClient db;
    private final Clock clock;
    private final String ownerPhone;

    VisitDeadlines(Cancellations cancellations, Cases cases, SmsOutbox sms, Settings settings, JdbcClient db, Clock clock,
                   @org.springframework.beans.factory.annotation.Value("${app.owner-phone:}") String ownerPhone) {
        this.ownerPhone = ownerPhone;
        this.cancellations = cancellations;
        this.cases = cases;
        this.sms = sms;
        this.settings = settings;
        this.db = db;
        this.clock = clock;
    }

    @Scheduled(fixedDelay = 60_000, initialDelay = 70_000)
    public void run() {
        for (UUID job : db.sql("SELECT id FROM jobs WHERE status IN ('BOOKED', 'ON_THE_WAY') AND frozen_at IS NULL AND starts_at <= ?")
                .param(Timestamp.from(clock.instant().minus(Duration.ofHours(settings.get("nobody_arrived_queue_hours"))))).query(UUID.class).list()) {
            safely("job " + job, () -> cancellations.nobodyArrived(job));
        }
        safely("the warning", this::warnAdmins);
        safely("the large decisions", this::largeDecisions);
        if (admins() > 1) return; // silence is never a yes
        for (UUID approval : db.sql("SELECT a.id FROM approvals a JOIN jobs j ON j.id = a.job_id WHERE a.status = 'WAITING' AND j.frozen_at IS NULL AND a.runs_at <= ?").param(Timestamp.from(clock.instant()))
                .query(UUID.class).list()) {
            safely("approval " + approval, () -> {
                try {
                    cases.runWithoutSecondAdmin(approval);
                } catch (ApiException e) {
                    cases.noLongerPossible(approval);
                }
            });
        }
    }

    /** One message for all of them. It names nobody, because an SMS can be read by others. */
    private void warnAdmins() {
        int due = db.sql("UPDATE cases SET warned_at = :now WHERE status = 'OPEN' AND warned_at IS NULL AND decide_by <= :soon")
                .param("now", Timestamp.from(clock.instant())).param("soon", Timestamp.from(clock.instant().plus(Duration.ofHours(settings.get("admin_warning_hours"))))).update();
        if (due == 0) return;
        for (String phone : db.sql("SELECT phone_number FROM users WHERE role = 'ADMIN' AND status = 'ACTIVE'").query(String.class).list()) {
            sms.send(phone, "Zeidi: " + (due == 1 ? "1 case" : due + " cases") + " must be decided within " + settings.get("admin_warning_hours") + " hours. Open To do in Zeidi.");
        }
    }

    private int admins() {
        return db.sql("SELECT count(*) FROM users WHERE role = 'ADMIN' AND status = 'ACTIVE'").query(Integer.class).single();
    }

    /** With two admins or more: remind the others once, then tell the owner. The decision keeps waiting (A-31). */
    private void largeDecisions() {
        if (admins() < 2) return;
        Timestamp now = Timestamp.from(clock.instant());
        for (UUID asked : db.sql("UPDATE approvals SET reminded_at = :now WHERE status = 'WAITING' AND reminded_at IS NULL AND asked_at <= :then RETURNING asked_by").param("now", now)
                .param("then", Timestamp.from(clock.instant().minus(Duration.ofHours(settings.get("approval_remind_hours"))))).query(UUID.class).list()) {
            for (String phone : db.sql("SELECT phone_number FROM users WHERE role = 'ADMIN' AND status = 'ACTIVE' AND id <> ?").param(asked).query(String.class).list()) {
                sms.send(phone, "Zeidi: a large decision still waits for you. Open To do in Zeidi.");
            }
        }
        int late = db.sql("UPDATE approvals SET owner_told_at = :now WHERE status = 'WAITING' AND owner_told_at IS NULL AND runs_at <= :now").param("now", now).update();
        if (late > 0) owner().ifPresent(phone -> sms.send(phone, "Zeidi: no second admin has answered about a large decision. It will not happen by itself. Please ask them."));
    }

    /** From the settings, or else the first admin. */
    private java.util.Optional<String> owner() {
        return com.tasker.account.PhoneNumbers.find(ownerPhone).or(() -> db.sql("SELECT phone_number FROM users WHERE role = 'ADMIN' AND status = 'ACTIVE' ORDER BY created_at, id LIMIT 1")
                .query(String.class).optional());
    }

    private static void safely(String what, Runnable work) {
        try {
            work.run();
        } catch (RuntimeException e) {
            log.error("The deadline of {} could not be handled. It is tried again in a minute.", what, e);
        }
    }
}
