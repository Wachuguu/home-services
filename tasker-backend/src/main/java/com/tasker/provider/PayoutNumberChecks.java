package com.tasker.provider;

import com.tasker.account.AccountService;
import com.tasker.account.Attempts.Source;
import com.tasker.account.PhoneNumbers;
import com.tasker.account.ServerKey;
import com.tasker.admin.AdminActions;
import com.tasker.catalogue.Settings;
import com.tasker.exception.ApiException;
import com.tasker.exception.ResourceNotFoundException;
import com.tasker.job.JobMessages;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * "I no longer have this number" (ACC-03). The usual code cannot reach a lost phone, so an admin compares an ID with a new selfie.
 * Payouts wait from the moment it is asked, and for the usual hours after it is approved.
 */
@Service
@Transactional
public class PayoutNumberChecks {

    public enum FileKind { ID, SELFIE }

    public record Check(UUID id, UUID providerId, String provider, String accountPhone, String oldNumber, String newNumber, String status, Instant askedAt) {}

    private static final Duration KEEP_PHOTOS = Duration.ofDays(7);

    private final AccountService accounts;
    private final ServerKey key;
    private final AdminActions actions;
    private final JobMessages messages;
    private final Settings settings;
    private final JdbcClient db;
    private final Clock clock;

    PayoutNumberChecks(AccountService accounts, ServerKey key, AdminActions actions, JobMessages messages, Settings settings, JdbcClient db, Clock clock) {
        this.accounts = accounts;
        this.key = key;
        this.actions = actions;
        this.messages = messages;
        this.settings = settings;
        this.db = db;
        this.clock = clock;
    }

    /** @return false when a code was sent to the new phone first */
    public boolean ask(UUID providerId, String typedPhone, String password, String code, byte[] id, byte[] selfie, Source source) {
        String phone = PhoneNumbers.require(typedPhone);
        if (code != null && !code.isBlank()) { // before the code is used up
            photo("idPhoto", id);
            photo("selfie", selfie);
        }
        if (!accounts.ownsNewPhone(providerId, phone, password, code, source)) return false;
        db.sql("SELECT id FROM users WHERE id = ? FOR UPDATE").param(providerId).query(UUID.class).single();
        db.sql("DELETE FROM payout_number_checks WHERE provider_id = ? AND status = 'PENDING'").param(providerId).update();
        UUID check = db.sql("INSERT INTO payout_number_checks (provider_id, new_phone, id_photo, selfie, status, asked_at) VALUES (?, ?, ?, ?, 'PENDING', ?) RETURNING id")
                .params(providerId, phone, key.encrypt(id), key.encrypt(selfie), now()).query(UUID.class).single();
        // If somebody else asked, the owner of the account hears it now, and not only after the change.
        tellOldNumbers(check(check), "Someone asked to send your Zeidi earnings to " + PhoneNumbers.masked(phone) + ". We check their ID first. If this was not you, call our team now.");
        return true;
    }

    private static void photo(String field, byte[] content) {
        if (content == null || ProviderApplications.photoType(content) == null) {
            throw ApiException.invalid(field, field.equals("selfie") ? "Add a selfie." : "Add a photo of your ID.");
        }
    }

    // ---- the admin

    @Transactional(readOnly = true)
    public Check check(UUID id) {
        return db.sql("SELECT n.id, n.provider_id, u.full_name AS provider, u.phone_number AS account_phone, coalesce(u.payout_phone, u.phone_number) AS old_number, "
                        + "n.new_phone AS new_number, n.status, n.asked_at FROM payout_number_checks n JOIN users u ON u.id = n.provider_id WHERE n.id = ?").param(id)
                .query(Check.class).optional().orElseThrow(() -> new ResourceNotFoundException("Check", "id", id));
    }

    public byte[] open(UUID adminId, UUID id, FileKind kind) {
        byte[] sealed = db.sql("SELECT content FROM (SELECT " + (kind == FileKind.ID ? "id_photo" : "selfie") + " AS content FROM payout_number_checks WHERE id = ?) f WHERE content IS NOT NULL")
                .param(id).query(byte[].class).optional().orElseThrow(() -> new ResourceNotFoundException("Photo", "id", id));
        actions.record(adminId, "VIEW_FILE", check(id).providerId(), kind.name());
        return key.decrypt(sealed);
    }

    public void approve(UUID adminId, UUID id, String reason) {
        Check check = decide(id, "APPROVED", reason);
        db.sql("UPDATE users SET payout_phone = ?, payout_phone_changed_at = ? WHERE id = ?").params(check.newNumber(), now(), check.providerId()).update();
        actions.record(adminId, "PAYOUT_NUMBER_APPROVED", check.providerId(), reason);
        String text = "Your Zeidi earnings now go to " + PhoneNumbers.masked(check.newNumber()) + ". The next payment is possible after " + settings.get("payout_number_hold_hours") + " hours.";
        messages.sms(check.newNumber(), text);
        tellOldNumbers(check, text + " If this was not you, call our team now.");
    }

    public void refuse(UUID adminId, UUID id, String reason) {
        Check check = decide(id, "REFUSED", reason);
        actions.record(adminId, "PAYOUT_NUMBER_REFUSED", check.providerId(), reason);
        String text = "We could not change where your Zeidi earnings go. Nothing changed. Please call our team.";
        messages.sms(check.newNumber(), text);
        tellOldNumbers(check, text);
    }

    /** @return as it was before */
    private Check decide(UUID id, String status, String reason) {
        Check before = check(id);
        if (db.sql("UPDATE payout_number_checks SET status = ?, decided_at = ?, reason = ? WHERE id = ? AND status = 'PENDING'").params(status, now(), reason, id).update() == 0) {
            throw new ApiException(HttpStatus.CONFLICT, "NOT_POSSIBLE_NOW", "This was already decided. Open the list again.");
        }
        return before;
    }

    private void tellOldNumbers(Check check, String text) {
        messages.sms(check.oldNumber(), text);
        if (!check.accountPhone().equals(check.oldNumber())) messages.sms(check.accountPhone(), text);
    }

    public int deleteOldPhotos() {
        return db.sql("UPDATE payout_number_checks SET id_photo = NULL, selfie = NULL WHERE decided_at < ? AND id_photo IS NOT NULL")
                .param(Timestamp.from(clock.instant().minus(KEEP_PHOTOS))).update();
    }

    private Timestamp now() {
        return Timestamp.from(clock.instant());
    }
}
