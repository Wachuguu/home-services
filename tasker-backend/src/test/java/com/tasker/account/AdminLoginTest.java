package com.tasker.account;

import com.tasker.support.IntegrationTest;
import com.tasker.support.People;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;

import java.nio.charset.StandardCharsets;
import java.time.Duration;

import static com.tasker.support.People.PASSWORD;
import static com.tasker.support.People.read;
import static org.assertj.core.api.Assertions.assertThat;

/** Admins: an authenticator code at every login, and short sessions (docs/SECURITY.md). */
class AdminLoginTest extends IntegrationTest {

    static final String PHONE = "0711000009";

    @BeforeEach
    void anAdmin() throws Exception {
        people.register("Boss", PHONE, "CLIENT");
        db.update("UPDATE users SET role = 'ADMIN'");
        db.update("DELETE FROM sessions");
    }

    @Test
    void codesMatchThePublishedExamples() { // RFC 6238, appendix B, last six digits
        byte[] secret = "12345678901234567890".getBytes(StandardCharsets.US_ASCII);
        assertThat(Authenticator.code(secret, 59 / 30)).isEqualTo("287082");
        assertThat(Authenticator.code(secret, 1111111109L / 30)).isEqualTo("081804");
        assertThat(Authenticator.code(secret, 2000000000L / 30)).isEqualTo("279037");
        assertThat(Authenticator.base32(secret)).isEqualTo("GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ");
    }

    @Test
    void thePasswordAloneNeverOpensAnAdminAccount() throws Exception {
        MockHttpServletResponse first = login();
        assertThat(first.getStatus()).isEqualTo(202);
        assertThat(read(first, "$.next")).isEqualTo("SET_UP_AUTHENTICATOR");
        assertThat(first.getContentAsString()).doesNotContain("accessToken");

        String key = read(first, "$.setupKey");
        assertThat(finish(first, code(key)).getStatus()).isEqualTo(200);

        clock.advance(Duration.ofMinutes(5));
        MockHttpServletResponse second = login();
        assertThat(second.getStatus()).isEqualTo(202);
        assertThat(read(second, "$.next")).isEqualTo("AUTHENTICATOR");
        assertThat(second.getContentAsString()).doesNotContain(key).doesNotContain("accessToken");
        assertThat(finish(second, code(key)).getStatus()).isEqualTo(200);
        assertThat(db.queryForList("SELECT authenticator_secret FROM users").toString()).doesNotContain(key);
    }

    @Test
    void aCodeSeenOverTheShoulderCannotBeUsedAgain() throws Exception {
        MockHttpServletResponse first = login();
        String key = read(first, "$.setupKey");
        String code = code(key);
        finish(first, code);
        assertThat(finish(login(), code).getStatus()).isEqualTo(400);
    }

    @Test
    void guessingCodesIsLimitedAcrossLogins() throws Exception {
        MockHttpServletResponse first = login();
        String key = read(first, "$.setupKey");
        finish(first, code(key));
        clock.advance(Duration.ofMinutes(5));
        for (int i = 0; i < 5; i++) {
            assertThat(finish(login(), "abcdef").getStatus()).isEqualTo(400);
        }
        assertThat(login().getStatus()).isEqualTo(429);
    }

    @Test
    void anAdminIsLoggedOutAfterFifteenQuietMinutes() throws Exception {
        MockHttpServletResponse done = fullLogin();
        String access = read(done, "$.accessToken");
        clock.advance(Duration.ofMinutes(14));
        assertThat(stats(access)).isEqualTo(200);
        String renewed = read(renew(read(done, "$.refreshToken")), "$.accessToken");
        clock.advance(Duration.ofMinutes(14));
        assertThat(stats(renewed)).isEqualTo(200);
        clock.advance(Duration.ofMinutes(16));
        assertThat(stats(renewed)).isEqualTo(401);
        assertThat(renew(read(done, "$.refreshToken")).getStatus()).isEqualTo(401);
    }

    @Test
    void anAdminIsLoggedOutAfterEightHoursEvenWhenBusy() throws Exception {
        MockHttpServletResponse now = fullLogin();
        for (int minutes = 0; minutes < 8 * 60; minutes += 10) {
            clock.advance(Duration.ofMinutes(10));
            now = renew(read(now, "$.refreshToken"));
            assertThat(now.getStatus()).isEqualTo(200);
        }
        clock.advance(Duration.ofMinutes(1));
        assertThat(renew(read(now, "$.refreshToken")).getStatus()).isEqualTo(401);
    }

    private int stats(String access) throws Exception {
        return people.get("admin/stats", access).getStatus();
    }

    private MockHttpServletResponse fullLogin() throws Exception {
        MockHttpServletResponse first = login();
        return finish(first, code(read(first, "$.setupKey")));
    }

    private MockHttpServletResponse login() throws Exception {
        return people.login(PHONE, PASSWORD, "Boss phone");
    }

    private MockHttpServletResponse renew(String token) throws Exception {
        return people.post("auth/refresh", null, "{\"refreshToken\":\"%s\"}".formatted(token));
    }

    private MockHttpServletResponse finish(MockHttpServletResponse step, String code) throws Exception {
        return people.post("auth/login/code", null, "{\"challengeId\":\"%s\",\"code\":\"%s\"}"
                .formatted(read(step, "$.challengeId"), code));
    }

    /** What the authenticator app would show now. */
    private String code(String base32) {
        java.io.ByteArrayOutputStream secret = new java.io.ByteArrayOutputStream();
        int buffer = 0, bits = 0;
        for (char c : base32.toCharArray()) {
            buffer = (buffer << 5) | "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567".indexOf(c);
            bits += 5;
            if (bits >= 8) { bits -= 8; secret.write(buffer >> bits); }
        }
        return Authenticator.code(secret.toByteArray(), clock.instant().getEpochSecond() / 30);
    }
}
