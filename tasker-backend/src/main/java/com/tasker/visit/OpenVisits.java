package com.tasker.visit;

import com.tasker.account.ServerKey;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** The planned visit of a paid job, and its start code. Only call this with the job locked. */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class OpenVisits {

    public record Visit(UUID id, UUID jobId, int codeVersion, int wrongTries, Instant setOffAt) {}

    private final ServerKey key;
    private final CaseQueue cases;
    private final JdbcClient db;
    private final Clock clock;

    OpenVisits(ServerKey key, CaseQueue cases, JdbcClient db, Clock clock) {
        this.key = key;
        this.cases = cases;
        this.db = db;
        this.clock = clock;
    }

    /** @return the code, for the client only */
    public String open(UUID jobId, UUID providerId) {
        db.sql("INSERT INTO visits (job_id, provider_id, created_at) VALUES (?, ?, ?)").params(jobId, providerId, now()).update();
        return code(of(jobId).orElseThrow());
    }

    public Optional<Visit> of(UUID jobId) {
        return db.sql("SELECT id, job_id, code_version, wrong_tries, set_off_at FROM visits WHERE job_id = ? AND arrived_at IS NULL AND closed_at IS NULL")
                .param(jobId).query(Visit.class).optional();
    }

    /** Four digits that nobody can work out without the server's key. */
    String code(Visit visit) {
        String hash = key.hashOfCode("start-code", visit.id() + ":" + visit.codeVersion());
        return "%04d".formatted(Long.parseLong(hash.substring(0, 15), 16) % 10_000);
    }

    void wrongTry(Visit visit) {
        db.sql("UPDATE visits SET wrong_tries = wrong_tries + 1 WHERE id = ?").param(visit.id()).update();
    }

    void newCode(Visit visit) {
        db.sql("UPDATE visits SET wrong_tries = 0, code_version = code_version + 1 WHERE id = ?").param(visit.id()).update();
    }

    void setOff(Visit visit) {
        db.sql("UPDATE visits SET set_off_at = ? WHERE id = ?").params(now(), visit.id()).update();
    }

    void arrived(Visit visit, boolean byAdmin) {
        db.sql("UPDATE visits SET arrived_at = ?, started_by_admin = ? WHERE id = ?").params(now(), byAdmin, visit.id()).update();
        cases.drop(visit.jobId());
    }

    /** It will not happen. The code stops working, and there is nothing left to decide about it. */
    public void close(UUID jobId) {
        db.sql("UPDATE visits SET closed_at = ? WHERE job_id = ? AND arrived_at IS NULL AND closed_at IS NULL").params(now(), jobId).update();
        cases.drop(jobId);
    }

    private Timestamp now() {
        return Timestamp.from(clock.instant());
    }
}
