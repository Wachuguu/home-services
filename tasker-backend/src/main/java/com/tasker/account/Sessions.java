package com.tasker.account;

import com.tasker.exception.ApiException;
import com.tasker.model.UserRole;
import com.tasker.security.JwtTokenProvider;
import com.tasker.security.UserPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;

/**
 * Who is logged in. The access token works for 15 minutes. The refresh token works once and gives a new pair.
 * Clients and providers stay logged in for 30 days after their last use. Admins: 15 minutes, and 8 hours in total.
 */
@Component
public class Sessions {

    static final Duration QUIET_LIMIT = Duration.ofDays(30);
    static final Duration ADMIN_QUIET_LIMIT = Duration.ofMinutes(15);
    static final Duration ADMIN_TOTAL_LIMIT = Duration.ofHours(8);
    /** A lost answer on a bad connection may be asked for again within this time. */
    static final Duration LOST_ANSWER = Duration.ofSeconds(60);

    public record Tokens(String accessToken, String refreshToken) {}

    private record Row(UUID id, UUID userId, UserRole role, boolean active, Instant createdAt, Instant lastUsedAt, Instant endedAt) {}

    private final SecureRandom random = new SecureRandom();
    private final JdbcClient db;
    private final JwtTokenProvider jwt;
    private final Clock clock;

    public Sessions(JdbcClient db, JwtTokenProvider jwt, Clock clock) {
        this.db = db;
        this.jwt = jwt;
        this.clock = clock;
    }

    @Transactional
    public Tokens start(UUID userId) {
        Timestamp now = Timestamp.from(clock.instant());
        UUID session = db.sql("INSERT INTO sessions (user_id, created_at, last_used_at) VALUES (?, ?, ?) RETURNING id")
                .params(userId, now, now).query(UUID.class).single();
        return issue(session, userId);
    }

    @Transactional(noRollbackFor = ApiException.class)
    public Tokens renew(String refreshToken) {
        String hash = ServerKey.sha256(refreshToken == null ? "" : refreshToken);
        UUID sessionId = db.sql("SELECT session_id FROM refresh_tokens WHERE token_hash = ?")
                .param(hash).query(UUID.class).optional().orElseThrow(Sessions::ended);
        // Always the session first, then its tokens, so that two renewals wait for each other.
        Row session = read(sessionId, true);
        Instant usedAt = db.sql("SELECT used_at FROM refresh_tokens WHERE token_hash = ?").param(hash)
                .query((row, n) -> new Instant[]{instant(row.getTimestamp(1))}).single()[0];
        Instant now = clock.instant();
        if (!alive(session, now)) {
            throw ended();
        }
        if (usedAt != null && usedAt.plus(LOST_ANSWER).isBefore(now)) {
            end(sessionId); // An old key came back: someone has a copy. Nobody keeps this session.
            throw ended();
        }
        db.sql("UPDATE refresh_tokens SET used_at = coalesce(used_at, ?) WHERE token_hash = ?")
                .params(Timestamp.from(now), hash).update();
        db.sql("UPDATE sessions SET last_used_at = ? WHERE id = ?").params(Timestamp.from(now), sessionId).update();
        return issue(sessionId, session.userId());
    }

    /** Asked on every request, so logout and suspension work at once. */
    @Transactional
    public Optional<UserPrincipal> personIn(UUID sessionId, UUID userId) {
        Row session = read(sessionId, false);
        Instant now = clock.instant();
        if (session == null || !session.userId().equals(userId) || !alive(session, now)) {
            return Optional.empty();
        }
        if (session.role() == UserRole.ADMIN && session.lastUsedAt().plusSeconds(30).isBefore(now)) {
            db.sql("UPDATE sessions SET last_used_at = ? WHERE id = ?").params(Timestamp.from(now), sessionId).update();
        }
        return Optional.of(new UserPrincipal(userId, session.role(), sessionId));
    }

    @Transactional
    public void end(UUID sessionId) {
        db.sql("UPDATE sessions SET ended_at = coalesce(ended_at, ?) WHERE id = ?")
                .params(Timestamp.from(clock.instant()), sessionId).update();
    }

    @Transactional
    public void endByRefreshToken(String refreshToken) {
        db.sql("SELECT session_id FROM refresh_tokens WHERE token_hash = ?").param(ServerKey.sha256(refreshToken))
                .query(UUID.class).optional().ifPresent(this::end);
    }

    @Transactional
    public void endAll(UUID userId) {
        db.sql("UPDATE sessions SET ended_at = ? WHERE user_id = ? AND ended_at IS NULL")
                .params(Timestamp.from(clock.instant()), userId).update();
    }

    @Transactional
    public int deleteOld() {
        return db.sql("DELETE FROM sessions WHERE last_used_at < ?")
                .param(Timestamp.from(clock.instant().minus(QUIET_LIMIT.plusDays(1)))).update();
    }

    private Tokens issue(UUID sessionId, UUID userId) {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String refresh = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        db.sql("INSERT INTO refresh_tokens (token_hash, session_id, created_at) VALUES (?, ?, ?)")
                .params(ServerKey.sha256(refresh), sessionId, Timestamp.from(clock.instant())).update();
        return new Tokens(jwt.generateToken(userId, sessionId), refresh);
    }

    private static boolean alive(Row session, Instant now) {
        if (!session.active() || session.endedAt() != null) {
            return false;
        }
        boolean admin = session.role() == UserRole.ADMIN;
        return !session.lastUsedAt().plus(admin ? ADMIN_QUIET_LIMIT : QUIET_LIMIT).isBefore(now)
                && !(admin && session.createdAt().plus(ADMIN_TOTAL_LIMIT).isBefore(now));
    }

    private Row read(UUID sessionId, boolean lock) {
        return db.sql("SELECT s.*, u.role, u.status FROM sessions s JOIN users u ON u.id = s.user_id WHERE s.id = ?"
                        + (lock ? " FOR UPDATE OF s" : ""))
                .param(sessionId)
                .query((row, n) -> new Row(sessionId, row.getObject("user_id", UUID.class), UserRole.valueOf(row.getString("role")),
                        "ACTIVE".equals(row.getString("status")), instant(row.getTimestamp("created_at")),
                        instant(row.getTimestamp("last_used_at")), instant(row.getTimestamp("ended_at"))))
                .optional().orElse(null);
    }

    private static Instant instant(Timestamp time) {
        return time == null ? null : time.toInstant();
    }

    private static ApiException ended() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "SESSION_ENDED", "Please log in again to continue.");
    }
}
