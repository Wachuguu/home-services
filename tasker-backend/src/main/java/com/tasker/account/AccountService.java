package com.tasker.account;

import com.tasker.account.Attempts.Source;
import com.tasker.account.Codes.Challenge;
import com.tasker.account.Codes.Purpose;
import com.tasker.catalogue.Settings;
import com.tasker.exception.ApiException;
import com.tasker.job.JobMessages;
import com.tasker.model.User;
import com.tasker.model.UserRole;
import com.tasker.model.UserStatus;
import com.tasker.repository.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;

/**
 * Joining, logging in, phone codes and forgotten passwords. The rules are in docs/SECURITY.md.
 * A refusal must not undo the counting of wrong tries, so an ApiException does not roll back.
 */
@Service
@Transactional(noRollbackFor = ApiException.class)
public class AccountService {

    private static final Duration AFTER_RESET = Duration.ofHours(24);

    /** Either {@code tokens} is set and the person is in, or {@code next} says which code is still needed. */
    public record Login(User user, Sessions.Tokens tokens, NextStep next) {}

    /** The setup values are only for an admin who has no authenticator app yet. */
    public record NextStep(Purpose code, UUID challengeId, String setupKey, String setupLink) {}

    private final UserRepository users;
    private final Passwords passwords;
    private final Attempts attempts;
    private final Codes codes;
    private final Sessions sessions;
    private final Authenticator authenticator;
    private final ServerKey key;
    private final JobMessages messages;
    private final Settings settings;
    private final JdbcClient db;
    private final Clock clock;
    private final String appName;

    public AccountService(UserRepository users, Passwords passwords, Attempts attempts, Codes codes, Sessions sessions,
                          Authenticator authenticator, ServerKey key, JobMessages messages, Settings settings, JdbcClient db, Clock clock,
                          @Value("${app.name}") String appName) {
        this.users = users;
        this.messages = messages;
        this.settings = settings;
        this.passwords = passwords;
        this.attempts = attempts;
        this.codes = codes;
        this.sessions = sessions;
        this.authenticator = authenticator;
        this.key = key;
        this.db = db;
        this.clock = clock;
        this.appName = appName;
    }

    // ---- joining

    public Login register(String fullName, String typedPhone, String password, UserRole role, Source source) {
        if (role != UserRole.CLIENT && role != UserRole.PROVIDER) {
            throw ApiException.invalid("role", "Choose client or provider.");
        }
        String phone = PhoneNumbers.require(typedPhone);
        String hash = passwords.check("password", password, phone);
        attempts.signUp(phone, source);
        if (users.existsByPhoneNumber(phone)) {
            throw new ApiException(HttpStatus.CONFLICT, "ALREADY_EXISTS",
                    "This phone number already has an account. Log in, or reset your password.");
        }
        User user = users.saveAndFlush(User.builder().fullName(fullName.trim()).phoneNumber(phone)
                .passwordHash(hash).role(role).build());
        return letIn(user, deviceHash(source));
    }

    /** @return false when the phone was verified before, so no code is needed. */
    public boolean sendPhoneCode(UUID userId, Source source) {
        User user = users.findById(userId).orElseThrow();
        if (user.getPhoneVerifiedAt() != null) {
            return false;
        }
        if (!attempts.maySendSms(user.getPhoneNumber(), source)) {
            throw tooManyCodes();
        }
        codes.sendSms(userId, user.getPhoneNumber(), Purpose.VERIFY_PHONE, null);
        return true;
    }

    public void verifyPhone(UUID userId, String code) {
        User user = users.findById(userId).orElseThrow();
        if (user.getPhoneVerifiedAt() != null) {
            return;
        }
        if (!codes.openFor(userId, Purpose.VERIFY_PHONE).map(challenge -> codes.use(challenge, code)).orElse(false)) {
            throw Codes.wrong();
        }
        user.setPhoneVerifiedAt(clock.instant());
    }

    // ---- logging in

    public Login login(String typedPhone, String password, Source source) {
        String phone = PhoneNumbers.require(typedPhone);
        attempts.checkLogin(phone, source);
        User user = users.findByPhoneNumber(phone).orElse(null);
        if (!passwords.matches(password, user == null ? null : user.getPasswordHash())) {
            attempts.wrongLogin(phone, source);
            throw new ApiException(HttpStatus.UNAUTHORIZED, "WRONG_LOGIN",
                    "That phone number and password do not match. Try again, or reset your password.");
        }
        refuseSuspended(user);
        String device = deviceHash(source);
        if (user.getRole() == UserRole.ADMIN) {
            return new Login(user, null, authenticatorStep(user, device));
        }
        if (!isKnownDevice(user.getId(), device)
                && (attempts.looksSuspicious(phone, source) || resetRecently(user))) {
            if (!attempts.maySendSms(phone, source)) {
                throw tooManyCodes();
            }
            UUID challenge = codes.sendSms(user.getId(), phone, Purpose.LOGIN, device);
            return new Login(user, null, new NextStep(Purpose.LOGIN, challenge, null, null));
        }
        return letIn(user, device);
    }

    /** The second step, for admins and for suspicious logins. */
    public Login loginWithCode(UUID challengeId, String code, Source source) {
        Challenge challenge = codes.openById(challengeId).filter(open -> switch (open.purpose()) {
            case LOGIN, AUTHENTICATOR, SET_UP_AUTHENTICATOR -> true;
            case VERIFY_PHONE, RESET_PASSWORD, PAYOUT_NUMBER -> false; // these codes must never open an account here
        }).orElseThrow(Codes::wrong);
        User user = users.findById(challenge.userId()).orElseThrow(Codes::wrong);
        boolean right = challenge.purpose() == Purpose.LOGIN
                ? codes.use(challenge, code)
                : codes.use(challenge, typed -> authenticatorAccepts(challenge, typed), code);
        if (!right) {
            attempts.wrongLogin(user.getPhoneNumber(), source);
            throw Codes.wrong();
        }
        refuseSuspended(user);
        return letIn(user, challenge.deviceHash());
    }

    // ---- forgotten password

    /** Never says whether the number has an account. */
    public void askForReset(String typedPhone, Source source) {
        String phone = PhoneNumbers.require(typedPhone);
        boolean allowed = attempts.maySendSms(phone, source);
        Optional<User> user = users.findByPhoneNumber(phone);
        if (allowed && user.isPresent()) {
            codes.sendSms(user.get().getId(), phone, Purpose.RESET_PASSWORD, null);
        }
    }

    public void reset(String typedPhone, String code, String newPassword, Source source) {
        String phone = PhoneNumbers.require(typedPhone);
        String hash = passwords.check("newPassword", newPassword, phone); // first, so a weak one does not use up the code
        User user = users.findByPhoneNumber(phone).orElseThrow(Codes::wrong);
        if (!codes.openFor(user.getId(), Purpose.RESET_PASSWORD).map(open -> codes.use(open, code)).orElse(false)) {
            throw Codes.wrong();
        }
        Instant now = clock.instant();
        user.setPasswordHash(hash);
        user.setPasswordResetAt(now);
        if (user.getPhoneVerifiedAt() == null) {
            user.setPhoneVerifiedAt(now); // the code reached this phone
        }
        sessions.endAll(user.getId());
        attempts.clearLogin(phone);
        remember(user.getId(), deviceHash(source));
    }

    // ---- where the earnings go

    /**
     * Needs the password and a code, because someone holding an unlocked phone could otherwise send the earnings to themselves (ACC-03).
     * @param code empty the first time
     * @return false when a code was sent and nothing changed yet
     */
    public boolean changePayoutNumber(UUID userId, String typedPhone, String password, String code, Source source) {
        User user = users.findById(userId).orElseThrow();
        if (user.getRole() != UserRole.PROVIDER) {
            throw new org.springframework.security.access.AccessDeniedException("Only providers earn");
        }
        String phone = PhoneNumbers.require(typedPhone), mine = user.getPhoneNumber();
        attempts.checkLogin(mine, source);
        if (!passwords.matches(password, user.getPasswordHash())) {
            attempts.wrongLogin(mine, source);
            throw ApiException.invalid("password", "That password is not right. Try again, or reset it.");
        }
        String before = user.getPayoutPhone() == null ? mine : user.getPayoutPhone();
        if (phone.equals(before)) {
            throw ApiException.invalid("phoneNumber", "Your earnings already go to this number.");
        }
        String number = ServerKey.sha256(phone);
        if (code == null || code.isBlank()) {
            if (!attempts.maySendSms(mine, source)) {
                throw tooManyCodes();
            }
            codes.sendSms(userId, mine, Purpose.PAYOUT_NUMBER, number, "It sends your earnings to " + PhoneNumbers.masked(phone) + ". ");
            return false;
        }
        if (!codes.openFor(userId, Purpose.PAYOUT_NUMBER).filter(open -> number.equals(open.deviceHash())).map(open -> codes.use(open, code)).orElse(false)) {
            throw Codes.wrong();
        }
        user.setPayoutPhone(phone);
        user.setPayoutPhoneChangedAt(clock.instant());
        messages.sms(before, "Your " + appName + " earnings now go to " + PhoneNumbers.masked(phone) + ". For your safety, nothing is sent for the next "
                + settings.get("payout_number_hold_hours") + " hours. If this was not you, reset your password now and call our team.");
        return true;
    }

    /**
     * "I no longer have this number": the code goes to the new phone, and an admin compares the ID later.
     * @return false when a code was sent and nothing was asked yet
     */
    public boolean ownsNewPhone(UUID userId, String phone, String password, String code, Source source) {
        User user = users.findById(userId).orElseThrow();
        String mine = user.getPhoneNumber();
        attempts.checkLogin(mine, source);
        if (!passwords.matches(password, user.getPasswordHash())) {
            attempts.wrongLogin(mine, source);
            throw ApiException.invalid("password", "That password is not right. Try again, or reset it.");
        }
        String number = ServerKey.sha256("lost " + phone);
        if (code == null || code.isBlank()) {
            if (!attempts.maySendSms(mine, source)) {
                throw tooManyCodes();
            }
            codes.sendSms(userId, phone, Purpose.PAYOUT_NUMBER, number, "It asks us to send earnings to this phone. ");
            return false;
        }
        if (!codes.openFor(userId, Purpose.PAYOUT_NUMBER).filter(open -> number.equals(open.deviceHash())).map(open -> codes.use(open, code)).orElse(false)) {
            throw Codes.wrong();
        }
        return true;
    }

    // ---- helpers

    private Login letIn(User user, String device) {
        attempts.clearLogin(user.getPhoneNumber());
        remember(user.getId(), device);
        return new Login(user, sessions.start(user.getId()), null);
    }

    private NextStep authenticatorStep(User admin, String device) {
        if (admin.getAuthenticatorSecret() != null) {
            return new NextStep(Purpose.AUTHENTICATOR,
                    codes.create(admin.getId(), Purpose.AUTHENTICATOR, null, null, device), null, null);
        }
        byte[] secret = authenticator.newSecret();
        String setupKey = Authenticator.base32(secret);
        String sealed = Base64.getEncoder().encodeToString(key.encrypt(secret));
        String name = URLEncoder.encode(appName, StandardCharsets.UTF_8);
        return new NextStep(Purpose.SET_UP_AUTHENTICATOR,
                codes.create(admin.getId(), Purpose.SET_UP_AUTHENTICATOR, null, sealed, device), setupKey,
                "otpauth://totp/" + name + ":admin?secret=" + setupKey + "&issuer=" + name);
    }

    private boolean authenticatorAccepts(Challenge challenge, String typed) {
        boolean setUp = challenge.purpose() == Purpose.SET_UP_AUTHENTICATOR;
        User admin = users.findById(challenge.userId()).orElseThrow(Codes::wrong);
        String sealed = setUp ? challenge.secret() : admin.getAuthenticatorSecret();
        if (sealed == null || (setUp && admin.getAuthenticatorSecret() != null)) {
            return false;
        }
        OptionalLong step = authenticator.matchingStep(
                key.decrypt(Base64.getDecoder().decode(sealed)), typed, admin.getAuthenticatorLastStep());
        // The database has the last word, so that one code never works twice, not even at the same moment.
        return step.isPresent() && db.sql("UPDATE users SET authenticator_secret = ?, authenticator_last_step = ? "
                        + "WHERE id = ? AND authenticator_last_step < ?")
                .params(sealed, step.getAsLong(), admin.getId(), step.getAsLong()).update() == 1;
    }

    private boolean resetRecently(User user) {
        return user.getPasswordResetAt() != null && user.getPasswordResetAt().plus(AFTER_RESET).isAfter(clock.instant());
    }

    private boolean isKnownDevice(UUID userId, String device) {
        return device != null && db.sql("SELECT count(*) FROM known_devices WHERE user_id = ? AND device_hash = ?")
                .params(userId, device).query(Integer.class).single() > 0;
    }

    private void remember(UUID userId, String device) {
        if (device != null) {
            db.sql("INSERT INTO known_devices (user_id, device_hash, first_seen) VALUES (?, ?, ?) ON CONFLICT DO NOTHING")
                    .params(userId, device, Timestamp.from(clock.instant())).update();
        }
    }

    private static String deviceHash(Source source) {
        return source.device() == null ? null : ServerKey.sha256(source.device());
    }

    private static void refuseSuspended(User user) {
        if (user.getStatus() == UserStatus.SUSPENDED) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCOUNT_SUSPENDED",
                    "This account is suspended. Contact support to find out why.");
        }
    }

    private static ApiException tooManyCodes() {
        return Attempts.tooMany("We have sent enough codes for now. Use the newest one, or try again in an hour.");
    }
}
