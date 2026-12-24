package com.tasker.admin;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.util.UUID;

/** Every admin action is written down in the same transaction as the action itself. The database refuses changes. */
@Component
public class AdminActions {

    private final JdbcClient db;
    private final Clock clock;

    public AdminActions(JdbcClient db, Clock clock) {
        this.db = db;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void record(UUID adminId, String action, UUID targetId, String reason) {
        db.sql("INSERT INTO admin_actions (admin_id, action, target_id, reason, at) VALUES (?, ?, ?, ?, ?)")
                .params(adminId, action, targetId, reason, Timestamp.from(clock.instant())).update();
    }
}
