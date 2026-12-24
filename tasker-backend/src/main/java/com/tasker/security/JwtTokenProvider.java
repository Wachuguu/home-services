package com.tasker.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.Optional;
import java.util.UUID;

/** The access token: a signed note that says which person and which login, valid for 15 minutes. */
@Component
public class JwtTokenProvider {

    private static final Duration LIFETIME = Duration.ofMinutes(15);

    public record Content(UUID userId, UUID sessionId) {}

    private final SecretKey key;
    private final Clock clock;

    public JwtTokenProvider(@Value("${app.jwt.secret}") String secret, Clock clock) {
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.clock = clock;
    }

    public String generateToken(UUID userId, UUID sessionId) {
        Instant now = clock.instant();
        return Jwts.builder().subject(userId.toString()).claim("sid", sessionId.toString())
                .issuedAt(Date.from(now)).expiration(Date.from(now.plus(LIFETIME))).signWith(key).compact();
    }

    /** Empty when the token is changed, expired or not ours. */
    public Optional<Content> read(String token) {
        try {
            Claims claims = Jwts.parser().clock(() -> Date.from(clock.instant())).verifyWith(key).build()
                    .parseSignedClaims(token).getPayload();
            return Optional.of(new Content(UUID.fromString(claims.getSubject()),
                    UUID.fromString(claims.get("sid", String.class))));
        } catch (JwtException | IllegalArgumentException | NullPointerException e) {
            return Optional.empty();
        }
    }
}
