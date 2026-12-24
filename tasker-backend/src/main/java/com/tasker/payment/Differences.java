package com.tasker.payment;

import com.tasker.admin.AdminActions;
import com.tasker.exception.ResourceNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Money that is not explained (PAY-07). Nothing is corrected by itself: a person looks at each one. */
@Component
@Transactional
public class Differences {

    private static final Logger log = LoggerFactory.getLogger(Differences.class);

    public record Difference(UUID id, String kind, UUID jobId, String text, Instant foundAt) {}

    private final AdminActions actions;
    private final JdbcClient db;
    private final Clock clock;

    Differences(AdminActions actions, JdbcClient db, Clock clock) {
        this.actions = actions;
        this.db = db;
        this.clock = clock;
    }

    /** The same one is listed once, also after an admin looked at it. */
    void found(String kind, UUID sourceId, UUID jobId, String text) {
        if (db.sql("INSERT INTO differences (kind, source_id, job_id, text, found_at) VALUES (?, ?, ?, ?, ?) ON CONFLICT DO NOTHING")
                .params(kind, sourceId, jobId, text, Timestamp.from(clock.instant())).update() == 1) {
            log.error("Money difference {} of job {}: {}", kind, jobId, text);
        }
    }

    @Transactional(readOnly = true)
    public List<Difference> open() {
        return db.sql("SELECT id, kind, job_id, text, found_at FROM differences WHERE closed_at IS NULL ORDER BY found_at, id LIMIT 200").query(Difference.class).list();
    }

    public void close(UUID id, UUID adminId, String reason) {
        if (db.sql("UPDATE differences SET closed_at = ? WHERE id = ? AND closed_at IS NULL").params(Timestamp.from(clock.instant()), id).update() == 0) {
            throw new ResourceNotFoundException("Difference", "id", id);
        }
        actions.record(adminId, "DIFFERENCE_CLOSED", id, reason);
    }
}
