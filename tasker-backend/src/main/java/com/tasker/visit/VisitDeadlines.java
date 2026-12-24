package com.tasker.visit;

import com.tasker.catalogue.Settings;
import com.tasker.exception.ApiException;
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
    private final Settings settings;
    private final JdbcClient db;
    private final Clock clock;

    VisitDeadlines(Cancellations cancellations, Cases cases, Settings settings, JdbcClient db, Clock clock) {
        this.cancellations = cancellations;
        this.cases = cases;
        this.settings = settings;
        this.db = db;
        this.clock = clock;
    }

    @Scheduled(fixedDelay = 60_000, initialDelay = 70_000)
    public void run() {
        for (UUID job : db.sql("SELECT id FROM jobs WHERE status IN ('BOOKED', 'ON_THE_WAY') AND starts_at <= ?")
                .param(Timestamp.from(clock.instant().minus(Duration.ofHours(settings.get("nobody_arrived_queue_hours"))))).query(UUID.class).list()) {
            safely("job " + job, () -> cancellations.nobodyArrived(job));
        }
        for (UUID approval : db.sql("SELECT id FROM approvals WHERE status = 'WAITING' AND runs_at <= ?").param(Timestamp.from(clock.instant()))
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

    private static void safely(String what, Runnable work) {
        try {
            work.run();
        } catch (RuntimeException e) {
            log.error("The deadline of {} could not be handled. It is tried again in a minute.", what, e);
        }
    }
}
