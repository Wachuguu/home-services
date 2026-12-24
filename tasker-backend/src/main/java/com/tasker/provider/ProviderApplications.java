package com.tasker.provider;

import com.tasker.account.PhoneNumbers;
import com.tasker.account.ServerKey;
import com.tasker.admin.AdminActions;
import com.tasker.exception.ApiException;
import com.tasker.exception.ResourceNotFoundException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** A provider applies, an admin checks and decides. Only an approved, active provider is shown to clients. */
@Service
@Transactional
public class ProviderApplications {

    public enum FileKind { ID_FRONT, ID_BACK, SELFIE }

    public record Offer(int serviceId, int priceKes) {}
    public record Referee(String name, String phoneNumber) {}
    /** What the provider sees. NONE means nothing was sent yet. */
    public record Mine(String status, String reason, Instant submittedAt, List<FileKind> photos) {}
    public record Summary(UUID providerId, String fullName, String phoneNumber, String status, Instant submittedAt, boolean suspended) {}
    public record Details(Summary provider, boolean phoneVerified, List<FileKind> photos, List<Referee> referees,
                          List<OfferedService> services, int openJobs) {}
    public record OfferedService(String name, int priceKes) {}

    private static final Duration KEEP_PHOTOS = Duration.ofDays(7);
    private static final int REFEREES = 2;

    private final JdbcClient db;
    private final ServerKey key;
    private final AdminActions actions;
    private final Clock clock;

    public ProviderApplications(JdbcClient db, ServerKey key, AdminActions actions, Clock clock) {
        this.db = db;
        this.key = key;
        this.actions = actions;
        this.clock = clock;
    }

    // ---- the provider

    @Transactional(readOnly = true)
    public Mine mine(UUID providerId) {
        List<FileKind> photos = photos(providerId);
        return db.sql("SELECT status, reason, submitted_at FROM provider_applications WHERE provider_id = ? "
                        + "ORDER BY submitted_at DESC, decided_at DESC NULLS FIRST LIMIT 1").param(providerId)
                .query((row, n) -> new Mine(row.getString(1), row.getString(2), row.getTimestamp(3).toInstant(), photos))
                .optional().orElse(new Mine("NONE", null, null, photos));
    }

    public void savePhoto(UUID providerId, FileKind kind, byte[] content) {
        if (photoType(content) == null) {
            throw ApiException.invalid("file", "Use a photo (JPEG or PNG).");
        }
        lockProvider(providerId);
        refuseWhenOpen(providerId);
        db.sql("INSERT INTO application_files (provider_id, kind, content, uploaded_at) VALUES (?, ?, ?, ?) "
                        + "ON CONFLICT (provider_id, kind) DO UPDATE SET content = excluded.content, uploaded_at = excluded.uploaded_at")
                .params(providerId, kind.name(), key.encrypt(content), now()).update();
    }

    public void submit(UUID providerId, List<Offer> offers, List<Referee> referees) {
        String ownPhone = lockProvider(providerId);
        refuseWhenOpen(providerId);
        if (photos(providerId).size() < FileKind.values().length) {
            throw ApiException.invalid("photos", "Add photos of both sides of your ID, and a selfie.");
        }
        Set<String> phones = new HashSet<>();
        for (Referee referee : referees) {
            phones.add(PhoneNumbers.find(referee.phoneNumber()).orElse(ownPhone));
        }
        phones.remove(ownPhone);
        if (referees.size() != REFEREES || phones.size() != REFEREES) {
            throw ApiException.invalid("referees", "Add two different people we can call, with their Kenyan mobile numbers.");
        }

        UUID application = db.sql("INSERT INTO provider_applications (provider_id, status, submitted_at) VALUES (?, 'PENDING', ?) RETURNING id")
                .params(providerId, now()).query(UUID.class).single();
        for (Referee referee : referees) {
            db.sql("INSERT INTO application_referees (application_id, name, phone_number) VALUES (?, ?, ?)")
                    .params(application, referee.name().trim(), PhoneNumbers.require(referee.phoneNumber())).update();
        }
        db.sql("DELETE FROM provider_skills WHERE provider_id = ?").param(providerId).update();
        for (Offer offer : offers) {
            int saved = db.sql("INSERT INTO provider_skills (provider_id, category_id, hourly_rate, verified) "
                            + "SELECT ?, id, ?, false FROM services WHERE id = ? AND visible ON CONFLICT DO NOTHING")
                    .params(providerId, offer.priceKes(), offer.serviceId()).update();
            if (saved != 1) {
                throw ApiException.invalid("services", "Choose each service once, from the list.");
            }
        }
    }

    // ---- the admin

    @Transactional(readOnly = true)
    public List<Summary> list(String status) {
        return summaries("a.status = ?", status);
    }

    @Transactional(readOnly = true)
    public Details details(UUID providerId) {
        Summary summary = summaries("u.id = ?", providerId).stream().findFirst().orElseThrow(() -> notFound(providerId));
        boolean phoneVerified = db.sql("SELECT phone_verified_at IS NOT NULL FROM users WHERE id = ?")
                .param(providerId).query(Boolean.class).single();
        List<Referee> referees = db.sql("SELECT r.name, r.phone_number FROM application_referees r JOIN provider_applications a "
                        + "ON a.id = r.application_id WHERE a.provider_id = ? AND a.submitted_at = ? ORDER BY r.name")
                .params(providerId, Timestamp.from(summary.submittedAt()))
                .query((row, n) -> new Referee(row.getString(1), row.getString(2))).list();
        List<OfferedService> services = db.sql("SELECT s.name, p.hourly_rate FROM provider_skills p JOIN services s "
                        + "ON s.id = p.category_id WHERE p.provider_id = ? ORDER BY s.name").param(providerId)
                .query((row, n) -> new OfferedService(row.getString(1), row.getInt(2))).list();
        int openJobs = db.sql("SELECT count(*) FROM jobs WHERE provider_id = ? AND status NOT IN ('COMPLETED', 'CANCELLED')")
                .param(providerId).query(Integer.class).single();
        return new Details(summary, phoneVerified, photos(providerId), referees, services, openJobs);
    }

    /** Opening an ID photo is an admin action too, so it is recorded. */
    public byte[] openPhoto(UUID adminId, UUID providerId, FileKind kind) {
        byte[] sealed = db.sql("SELECT content FROM application_files WHERE provider_id = ? AND kind = ?")
                .params(providerId, kind.name()).query(byte[].class).optional().orElseThrow(() -> notFound(providerId));
        actions.record(adminId, "VIEW_FILE", providerId, kind.name());
        return key.decrypt(sealed);
    }

    public void approve(UUID adminId, UUID providerId, String reason) {
        lockProvider(providerId);
        if (!db.sql("SELECT phone_verified_at IS NOT NULL FROM users WHERE id = ?").param(providerId).query(Boolean.class).single()) {
            throw notNow("This provider has not confirmed their phone number yet.");
        }
        decide(providerId, "APPROVED", reason);
        db.sql("UPDATE users SET approved_at = ? WHERE id = ?").params(now(), providerId).update();
        db.sql("UPDATE provider_skills SET verified = true WHERE provider_id = ?").param(providerId).update();
        actions.record(adminId, "APPROVE_PROVIDER", providerId, reason);
    }

    public void reject(UUID adminId, UUID providerId, String reason) {
        lockProvider(providerId);
        decide(providerId, "REJECTED", reason);
        actions.record(adminId, "REJECT_PROVIDER", providerId, reason);
    }

    /** Works at once: every request asks for this status (see Sessions). */
    public void setSuspended(UUID adminId, UUID providerId, boolean suspended, String reason) {
        lockProvider(providerId);
        int changed = db.sql("UPDATE users SET status = ? WHERE id = ? AND status <> ?")
                .params(suspended ? "SUSPENDED" : "ACTIVE", providerId, suspended ? "SUSPENDED" : "ACTIVE").update();
        if (changed == 0) {
            throw notNow(suspended ? "This provider is already suspended." : "This provider is not suspended.");
        }
        actions.record(adminId, suspended ? "SUSPEND_PROVIDER" : "UNSUSPEND_PROVIDER", providerId, reason);
    }

    // ---- helpers

    public int deleteOldPhotos() {
        return db.sql("DELETE FROM application_files f WHERE NOT EXISTS (SELECT 1 FROM provider_applications a "
                        + "WHERE a.provider_id = f.provider_id AND (a.status = 'PENDING' OR a.decided_at > ?)) AND f.uploaded_at < ?")
                .params(Timestamp.from(clock.instant().minus(KEEP_PHOTOS)), Timestamp.from(clock.instant().minus(KEEP_PHOTOS))).update();
    }

    /** From the file itself, never from what the sender says it is. */
    static String photoType(byte[] content) {
        if (content.length > 3 && (content[0] & 0xff) == 0xFF && (content[1] & 0xff) == 0xD8 && (content[2] & 0xff) == 0xFF) {
            return "image/jpeg";
        }
        if (content.length > 8 && (content[0] & 0xff) == 0x89 && content[1] == 'P' && content[2] == 'N' && content[3] == 'G') {
            return "image/png";
        }
        return null;
    }

    private void decide(UUID providerId, String status, String reason) {
        int changed = db.sql("UPDATE provider_applications SET status = ?, decided_at = ?, reason = ? "
                + "WHERE provider_id = ? AND status = 'PENDING'").params(status, now(), reason, providerId).update();
        if (changed == 0) {
            throw notNow("No application is waiting for a decision.");
        }
    }

    private void refuseWhenOpen(UUID providerId) {
        if (db.sql("SELECT count(*) FROM provider_applications WHERE provider_id = ? AND status <> 'REJECTED'")
                .param(providerId).query(Integer.class).single() > 0) {
            throw notNow("Your application was already sent. You cannot change it now.");
        }
    }

    /** One change at a time for each provider. Returns their phone number. */
    private String lockProvider(UUID providerId) {
        return db.sql("SELECT phone_number FROM users WHERE id = ? AND role = 'PROVIDER' FOR UPDATE")
                .param(providerId).query(String.class).optional().orElseThrow(() -> notFound(providerId));
    }

    private List<FileKind> photos(UUID providerId) {
        return db.sql("SELECT kind FROM application_files WHERE provider_id = ? ORDER BY kind").param(providerId)
                .query((row, n) -> FileKind.valueOf(row.getString(1))).list();
    }

    private List<Summary> summaries(String condition, Object value) {
        return db.sql("SELECT u.id, u.full_name, u.phone_number, u.status, a.status AS decision, a.submitted_at FROM users u "
                        + "JOIN LATERAL (SELECT * FROM provider_applications WHERE provider_id = u.id "
                        + "ORDER BY submitted_at DESC, decided_at DESC NULLS FIRST LIMIT 1) a ON true WHERE " + condition
                        + " ORDER BY a.submitted_at LIMIT 200").param(value)
                .query((row, n) -> new Summary(row.getObject("id", UUID.class), row.getString("full_name"),
                        row.getString("phone_number"), row.getString("decision"), row.getTimestamp("submitted_at").toInstant(),
                        "SUSPENDED".equals(row.getString("status")))).list();
    }

    private Timestamp now() {
        return Timestamp.from(clock.instant());
    }

    private static ApiException notNow(String message) {
        return new ApiException(HttpStatus.CONFLICT, "NOT_POSSIBLE_NOW", message);
    }

    private static ResourceNotFoundException notFound(UUID providerId) {
        return new ResourceNotFoundException("Provider", "id", providerId);
    }
}
