package com.tasker.job;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.util.UUID;

/** How we know that the client was told that the provider arrived and finished (A-17). Without it, no payout happens by itself. */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class ClientEvidence {

    private static final String ARRIVED = "(SELECT max(arrived_at) FROM visits WHERE job_id = :job)";
    private static final String FINISHED = "(SELECT finished_at FROM jobs WHERE id = :job)";

    private final JdbcClient db;
    private final Clock clock;

    ClientEvidence(JdbcClient db, Clock clock) {
        this.db = db;
        this.clock = clock;
    }

    /** The app shows both moments, so opening the job once is evidence for everything that happened before. */
    void clientOpened(UUID jobId) {
        write(jobId, "ARRIVAL", ARRIVED);
        write(jobId, "FINISH", FINISHED);
    }

    /** One line for each moment. It is only written again when there is something new to have seen. */
    private void write(UUID jobId, String moment, String since) {
        db.sql("INSERT INTO client_evidence (job_id, moment, how, at) SELECT :job, :moment, 'APP', :now WHERE " + since + " IS NOT NULL "
                        + "ON CONFLICT (job_id, moment, how) DO UPDATE SET at = excluded.at WHERE client_evidence.at < " + since)
                .param("job", jobId).param("moment", moment).param("now", Timestamp.from(clock.instant())).update();
    }

    /** After the last arrival and after the finish. */
    public boolean isComplete(UUID jobId) {
        return db.sql("SELECT count(DISTINCT moment) = 2 FROM client_evidence WHERE job_id = :job "
                + "AND at >= CASE moment WHEN 'ARRIVAL' THEN " + ARRIVED + " ELSE " + FINISHED + " END").param("job", jobId).query(Boolean.class).single();
    }
}
