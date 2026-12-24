package com.tasker.catalogue;

import com.tasker.exception.ApiException;
import com.tasker.exception.ResourceNotFoundException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.util.List;
import java.util.UUID;

/** Numbers an admin can change, each inside its own safe limits (ADM-03). */
@Component
@Transactional
public class Settings {

    public record Setting(String key, String description, int value, int startingValue, int lowest, int highest) {}

    private final JdbcClient db;
    private final Clock clock;

    public Settings(JdbcClient db, Clock clock) {
        this.db = db;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public int get(String key) {
        return db.sql("SELECT value FROM settings WHERE key = ?").param(key).query(Integer.class).single();
    }

    @Transactional(readOnly = true)
    public List<Setting> all() {
        return db.sql("SELECT * FROM settings ORDER BY key").query(Setting.class).list();
    }

    public void change(UUID adminId, String key, int value, String reason) {
        Setting now = db.sql("SELECT * FROM settings WHERE key = ? FOR UPDATE").param(key).query(Setting.class).optional()
                .orElseThrow(() -> new ResourceNotFoundException("Setting", "key", key));
        if (value < now.lowest() || value > now.highest()) {
            throw ApiException.invalid("value", "Choose a number from " + now.lowest() + " to " + now.highest() + ".");
        }
        db.sql("UPDATE settings SET value = ? WHERE key = ?").params(value, key).update();
        db.sql("INSERT INTO setting_changes (key, old_value, new_value, admin_id, reason, at) VALUES (?, ?, ?, ?, ?, ?)")
                .params(key, now.value(), value, adminId, reason, Timestamp.from(clock.instant())).update();
    }
}
