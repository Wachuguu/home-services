package com.tasker.account;

import com.tasker.exception.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;

/**
 * Counts wrong logins, SMS and new accounts, and says stop. The numbers are in docs/SECURITY.md.
 * Phone companies in Kenya put many customers behind one network address, so limits per network are high.
 */
@Component
@Transactional(propagation = Propagation.MANDATORY, noRollbackFor = ApiException.class)
public class Attempts {

    /** Where a request comes from. The device number is made by the app and may be missing. */
    public record Source(String network, String device) {}

    private static final Duration LOGIN_WINDOW = Duration.ofMinutes(15);
    private static final Duration HOUR = Duration.ofHours(1);
    private static final int WRONG_PER_ACCOUNT = 5;
    private static final int WRONG_PER_NETWORK = 100;
    private static final int SMS_PER_PHONE = 3;
    private static final int SMS_PER_NETWORK = 30;
    private static final int SMS_PER_DAY_FOR_EVERYONE = 500;
    private static final int SIGN_UPS_PER_NETWORK = 20;
    private static final int OTHER_ACCOUNTS_PER_DEVICE = 3;
    private static final int OTHER_ACCOUNTS_PER_NETWORK = 20;

    private final JdbcClient db;
    private final Clock clock;

    public Attempts(JdbcClient db, Clock clock) {
        this.db = db;
        this.clock = clock;
    }

    // ---- login

    /** Call first. Others trying the same account wait here, so guesses at the same moment are counted too. */
    public void checkLogin(String phone, Source source) {
        lock("login:" + phone);
        if (count("kind = 'WRONG_LOGIN' AND phone = :value AND NOT cleared", phone, LOGIN_WINDOW) >= WRONG_PER_ACCOUNT
                || count("kind = 'WRONG_LOGIN' AND network = :value", source.network(), LOGIN_WINDOW) >= WRONG_PER_NETWORK) {
            throw tooMany("Too many tries. Wait 15 minutes, or reset your password.");
        }
    }

    public void wrongLogin(String phone, Source source) {
        add("WRONG_LOGIN", phone, source);
    }

    /** After a full login or a reset the count starts again. The rows stay, for the checks below. */
    public void clearLogin(String phone) {
        db.sql("UPDATE attempts SET cleared = true WHERE kind = 'WRONG_LOGIN' AND phone = ?").param(phone).update();
    }

    /** Only asked about a device this account has not used before. */
    public boolean looksSuspicious(String phone, Source source) {
        return count("kind = 'WRONG_LOGIN' AND phone = :value", phone, HOUR) >= WRONG_PER_ACCOUNT
                || (source.device() != null && otherAccounts("device", source.device(), phone) >= OTHER_ACCOUNTS_PER_DEVICE)
                || otherAccounts("network", source.network(), phone) >= OTHER_ACCOUNTS_PER_NETWORK;
    }

    // ---- SMS and sign-up

    public boolean maySendSms(String phone, Source source) {
        lock("sms");
        if (count("kind = 'SMS' AND phone = :value", phone, HOUR) >= SMS_PER_PHONE
                || count("kind = 'SMS' AND network = :value", source.network(), HOUR) >= SMS_PER_NETWORK
                || count("kind = :value", "SMS", Duration.ofDays(1)) >= SMS_PER_DAY_FOR_EVERYONE) {
            return false;
        }
        add("SMS", phone, source);
        return true;
    }

    public void signUp(String phone, Source source) {
        lock("sign-up:" + source.network());
        if (count("kind = 'SIGN_UP' AND network = :value", source.network(), HOUR) >= SIGN_UPS_PER_NETWORK) {
            throw tooMany("Too many new accounts from this network. Please try again in an hour.");
        }
        add("SIGN_UP", phone, source);
    }

    public int deleteOld() {
        return db.sql("DELETE FROM attempts WHERE at < ?").param(Timestamp.from(clock.instant().minus(Duration.ofDays(2)))).update();
    }

    public static ApiException tooMany(String message) {
        return new ApiException(HttpStatus.TOO_MANY_REQUESTS, "TOO_MANY_TRIES", message);
    }

    private void add(String kind, String phone, Source source) {
        db.sql("INSERT INTO attempts (kind, phone, network, device, at) VALUES (?, ?, ?, ?, ?)")
                .params(kind, phone, source.network(), source.device(), Timestamp.from(clock.instant())).update();
    }

    private int count(String condition, String value, Duration window) {
        return db.sql("SELECT count(*) FROM attempts WHERE at > :since AND " + condition)
                .param("since", Timestamp.from(clock.instant().minus(window))).param("value", value)
                .query(Integer.class).single();
    }

    private int otherAccounts(String column, String value, String phone) {
        return db.sql("SELECT count(DISTINCT phone) FROM attempts WHERE kind = 'WRONG_LOGIN' AND at > :since AND phone <> :phone AND "
                        + column + " = :value")
                .param("since", Timestamp.from(clock.instant().minus(HOUR))).param("phone", phone).param("value", value)
                .query(Integer.class).single();
    }

    private void lock(String name) {
        db.sql("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))").param(name).query((row, n) -> 1).single();
    }
}
