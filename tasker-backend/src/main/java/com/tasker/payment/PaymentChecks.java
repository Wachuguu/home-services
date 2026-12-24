package com.tasker.payment;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

/** Asks M-Pesa about payments without a result: after 30 s, 60 s, 2 min, then every 10 min for 24 h (docs/FLOWS.md, section 9). */
@Component
public class PaymentChecks {

    private static final Logger log = LoggerFactory.getLogger(PaymentChecks.class);
    private static final List<Duration> FIRST = List.of(Duration.ofSeconds(30), Duration.ofSeconds(60), Duration.ofMinutes(2));
    private static final Duration LATER = Duration.ofMinutes(10);

    private record Due(UUID id, Instant createdAt) {}

    private final Payments payments;
    private final JdbcClient db;
    private final Clock clock;

    PaymentChecks(Payments payments, JdbcClient db, Clock clock) {
        this.payments = payments;
        this.db = db;
        this.clock = clock;
    }

    @Scheduled(fixedDelay = 3_000, initialDelay = 10_000)
    public void run() {
        Timestamp now = Timestamp.from(clock.instant());
        for (Due due : db.sql("SELECT id, created_at FROM payment_attempts WHERE next_check_at <= ? ORDER BY next_check_at LIMIT 50")
                .param(now).query(Due.class).list()) {
            // The next check is planned first. So two servers do not ask at the same time, and a crash only means asking later.
            if (db.sql("UPDATE payment_attempts SET next_check_at = CASE WHEN status = 'REVIEW' THEN NULL ELSE :next::timestamptz END "
                            + "WHERE id = :id AND next_check_at <= :now")
                    .param("next", next(due.createdAt()), java.sql.Types.TIMESTAMP).param("id", due.id()).param("now", now).update() == 0) continue;
            try {
                payments.check(due.id());
            } catch (RuntimeException e) {
                log.error("Payment {} could not be checked. It is tried again later.", due.id(), e);
            }
        }
        int unexplained = db.sql("UPDATE payment_attempts SET status = 'REVIEW', next_check_at = NULL "
                        + "WHERE status IN ('CREATED', 'PENDING', 'UNKNOWN') AND created_at <= ?")
                .param(Timestamp.from(clock.instant().minus(Payments.GIVE_UP))).update();
        if (unexplained > 0) log.error("{} payments have no result after 24 hours. An admin must look at them.", unexplained);
    }

    private Timestamp next(Instant sentAt) {
        Instant now = clock.instant();
        Instant next = Stream.concat(FIRST.stream().map(sentAt::plus), Stream.of(now.plus(LATER))).filter(at -> at.isAfter(now)).findFirst().orElseThrow();
        return next.isAfter(sentAt.plus(Payments.GIVE_UP)) ? null : Timestamp.from(next);
    }
}
