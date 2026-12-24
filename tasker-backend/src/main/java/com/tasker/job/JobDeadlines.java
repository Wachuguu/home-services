package com.tasker.job;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.util.UUID;

/** Every minute: jobs whose time is up. Anything missed during a restart is found by the next round (SYS-02). */
@Component
public class JobDeadlines {

    private static final Logger log = LoggerFactory.getLogger(JobDeadlines.class);

    private final JdbcClient db;
    private final Bookings bookings;
    private final com.tasker.catalogue.Settings settings;
    private final Clock clock;

    JobDeadlines(JdbcClient db, Bookings bookings, com.tasker.catalogue.Settings settings, Clock clock) {
        this.db = db;
        this.bookings = bookings;
        this.settings = settings;
        this.clock = clock;
    }

    @Scheduled(fixedDelay = 60_000, initialDelay = 60_000)
    public void run() {
        Timestamp now = Timestamp.from(clock.instant());
        Timestamp quietSince = Timestamp.from(clock.instant().minus(Duration.ofDays(settings.get("inactive_request_days"))));
        for (UUID job : db.sql("SELECT id FROM jobs j WHERE (status = 'ACCEPTED' AND pay_by <= :now) OR (status = 'REQUESTED' AND CASE "
                        + "WHEN EXISTS (SELECT 1 FROM job_invitations WHERE job_id = j.id AND status = 'WAITING') "
                        + "THEN EXISTS (SELECT 1 FROM job_invitations WHERE job_id = j.id AND status = 'WAITING' AND answer_by <= :now) "
                        + "ELSE last_activity_at <= :quiet END)")
                .param("now", now).param("quiet", quietSince).query(UUID.class).list()) {
            try {
                bookings.timeIsUp(job);
            } catch (RuntimeException e) {
                log.error("The deadline of job {} could not be handled. It is tried again in a minute.", job, e);
            }
        }
    }
}
