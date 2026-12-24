package com.tasker.account;

import com.tasker.exception.ApiException;
import com.tasker.sms.SmsOutbox;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

/** Six-digit codes: they last 5 minutes, work once, and die after 5 wrong tries. */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class Codes {

    public enum Purpose { VERIFY_PHONE, LOGIN, RESET_PASSWORD, AUTHENTICATOR, SET_UP_AUTHENTICATOR, PAYOUT_NUMBER }

    /** A step that waits for a code. */
    public record Challenge(UUID id, UUID userId, Purpose purpose, String codeHash, String secret, String deviceHash) {}

    private static final Duration LIFETIME = Duration.ofMinutes(5);
    private static final int WRONG_TRIES = 5;

    private final SecureRandom random = new SecureRandom();
    private final JdbcClient db;
    private final ServerKey key;
    private final SmsOutbox sms;
    private final String appName;
    private final Clock clock;

    public Codes(JdbcClient db, ServerKey key, SmsOutbox sms, Clock clock,
                 @Value("${app.name}") String appName) {
        this.appName = appName;
        this.db = db;
        this.key = key;
        this.sms = sms;
        this.clock = clock;
    }

    /** The message leaves after the code is safely saved. */
    public UUID sendSms(UUID userId, String phone, Purpose purpose, String deviceHash) {
        return sendSms(userId, phone, purpose, deviceHash, "");
    }

    /** @param what one sentence about what the code does, so nobody can be talked into giving it away for something else */
    public UUID sendSms(UUID userId, String phone, Purpose purpose, String deviceHash, String what) {
        String code = "%06d".formatted(random.nextInt(1_000_000));
        UUID id = create(userId, purpose, key.hashOfCode(purpose + ":" + userId, code), null, deviceHash);
        String text = appName + " code: " + code + ". " + what + "It works for 5 minutes. We never ask you for it by phone or message.";
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                sms.send(phone, text);
            }
        });
        return id;
    }

    /** Only the newest code of each kind works. */
    public UUID create(UUID userId, Purpose purpose, String codeHash, String secret, String deviceHash) {
        Instant now = clock.instant();
        db.sql("UPDATE codes SET used_at = ? WHERE user_id = ? AND purpose = ? AND used_at IS NULL")
                .params(Timestamp.from(now), userId, purpose.name()).update();
        return db.sql("INSERT INTO codes (user_id, purpose, code_hash, secret, device_hash, created_at, expires_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?) RETURNING id")
                .params(userId, purpose.name(), codeHash, secret, deviceHash, Timestamp.from(now), Timestamp.from(now.plus(LIFETIME)))
                .query(UUID.class).single();
    }

    public Optional<Challenge> openById(UUID id) {
        return open("id = ?", id);
    }

    public Optional<Challenge> openFor(UUID userId, Purpose purpose) {
        return open("user_id = ? AND purpose = ?", userId, purpose.name());
    }

    /** Uses the code up when it is right, and counts the try when it is wrong. */
    public boolean use(Challenge challenge, String code) {
        return use(challenge, typed -> key.hashOfCode(challenge.purpose() + ":" + challenge.userId(), typed)
                .equals(challenge.codeHash()), code);
    }

    public boolean use(Challenge challenge, Function<String, Boolean> check, String code) {
        boolean right = code != null && check.apply(code.replace(" ", ""));
        if (right) {
            db.sql("UPDATE codes SET used_at = ? WHERE id = ?").params(Timestamp.from(clock.instant()), challenge.id()).update();
        } else {
            db.sql("UPDATE codes SET wrong_tries = wrong_tries + 1 WHERE id = ?").param(challenge.id()).update();
        }
        return right;
    }

    public int deleteOld() {
        return db.sql("DELETE FROM codes WHERE expires_at < ?")
                .param(Timestamp.from(clock.instant().minus(Duration.ofDays(1)))).update();
    }

    public static ApiException wrong() {
        return new ApiException(HttpStatus.BAD_REQUEST, "WRONG_CODE",
                "That code is not right. Check the newest message, or ask for a new one.");
    }

    private Optional<Challenge> open(String condition, Object... values) {
        Object[] all = Arrays.copyOf(values, values.length + 1);
        all[values.length] = Timestamp.from(clock.instant());
        return db.sql("SELECT * FROM codes WHERE " + condition + " AND expires_at > ? AND used_at IS NULL AND wrong_tries < "
                        + WRONG_TRIES + " ORDER BY created_at DESC LIMIT 1 FOR UPDATE")
                .params(all)
                .query((row, n) -> new Challenge(row.getObject("id", UUID.class), row.getObject("user_id", UUID.class),
                        Purpose.valueOf(row.getString("purpose")), row.getString("code_hash"), row.getString("secret"),
                        row.getString("device_hash")))
                .optional();
    }
}
