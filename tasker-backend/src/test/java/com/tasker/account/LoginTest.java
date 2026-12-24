package com.tasker.account;

import com.tasker.support.IntegrationTest;
import com.tasker.support.People;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static com.tasker.support.People.PASSWORD;
import static com.tasker.support.People.read;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** ACC-02 and docs/SECURITY.md: safe login that stays out of the way. */
class LoginTest extends IntegrationTest {

    static final String PHONE = "0711000001";
    static final String HER_PHONE = "Amina phone";
    static final String WRONG = "not the right password";

    private String refresh;

    @BeforeEach
    void aminaHasAnAccount() throws Exception {
        MockHttpServletResponse joined = people.register("Amina", PHONE, "CLIENT");
        refresh = read(joined, "$.refreshToken");
    }

    // ---- staying logged in

    @Test
    void theWorkingKeyLastsFifteenMinutesAndIsRenewedSilently() throws Exception {
        String access = read(people.login(PHONE, PASSWORD, HER_PHONE), "$.accessToken");
        clock.advance(Duration.ofMinutes(16));
        assertThat(people.get("me", access).getStatus()).isEqualTo(401);
        assertThat(people.get("me", read(renew(refresh), "$.accessToken")).getStatus()).isEqualTo(200);
        assertThat(sms.messages()).isEmpty();
    }

    @Test
    void anyoneActiveEveryThirtyDaysIsNeverAskedAgain() throws Exception {
        for (int month = 0; month < 6; month++) {
            clock.advance(Duration.ofDays(29));
            MockHttpServletResponse renewed = renew(refresh);
            assertThat(renewed.getStatus()).isEqualTo(200);
            refresh = read(renewed, "$.refreshToken");
        }
    }

    @Test
    void afterThirtyQuietDaysTheLoginEnds() throws Exception {
        clock.advance(Duration.ofDays(30).plusSeconds(1));
        assertThat(renew(refresh).getStatus()).isEqualTo(401);
    }

    @Test
    void aLostAnswerDoesNotLogOut() throws Exception {
        assertThat(renew(refresh).getStatus()).isEqualTo(200); // this answer got lost on the way
        clock.advance(Duration.ofSeconds(50));
        MockHttpServletResponse again = renew(refresh);
        assertThat(again.getStatus()).isEqualTo(200);
        assertThat(renew(read(again, "$.refreshToken")).getStatus()).isEqualTo(200);
    }

    @Test
    void aStolenRenewalKeyUsedLaterEndsTheSession() throws Exception {
        MockHttpServletResponse renewed = renew(refresh);
        clock.advance(Duration.ofSeconds(61));
        assertThat(renew(refresh).getStatus()).isEqualTo(401);
        assertThat(renew(read(renewed, "$.refreshToken")).getStatus()).isEqualTo(401);
        assertThat(people.get("me", read(renewed, "$.accessToken")).getStatus()).isEqualTo(401);
    }

    @Test
    void renewalKeysAreNeverStoredReadable() {
        assertThat(db.queryForList("SELECT * FROM refresh_tokens").toString()).doesNotContain(refresh);
    }

    // ---- ending it

    @Test
    void logoutEndsTheSessionAtOnceAndOnlyThatOne() throws Exception {
        MockHttpServletResponse other = people.login(PHONE, PASSWORD, HER_PHONE);
        String access = read(renew(refresh), "$.accessToken");

        assertThat(people.post("auth/logout", access, null).getStatus()).isEqualTo(204);

        assertThat(people.get("me", access).getStatus()).isEqualTo(401);
        assertThat(renew(refresh).getStatus()).isEqualTo(401);
        assertThat(people.get("me", read(other, "$.accessToken")).getStatus()).isEqualTo(200);
    }

    @Test
    void suspensionStopsAtOnce() throws Exception {
        String access = read(people.login(PHONE, PASSWORD, HER_PHONE), "$.accessToken");
        db.update("UPDATE users SET status = 'SUSPENDED'");
        assertThat(people.get("me", access).getStatus()).isEqualTo(401);
        assertThat(renew(refresh).getStatus()).isEqualTo(401);
        assertThat(read(people.login(PHONE, PASSWORD, HER_PHONE), "$.code")).isEqualTo("ACCOUNT_SUSPENDED");
        assertThat(read(people.login(PHONE, WRONG, HER_PHONE), "$.code")).isEqualTo("WRONG_LOGIN");
    }

    // ---- the website keeps the renewal key where page scripts cannot read it

    @Test
    void theWebsiteGetsACookieAndNeverSeesTheKey() throws Exception {
        MockHttpServletResponse login = mvc.perform(post("/api/v1/auth/login").header("X-Client", "web")
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"phoneNumber":"%s","password":"%s","deviceId":"browser"}""".formatted(PHONE, PASSWORD)))
                .andReturn().getResponse();
        Cookie cookie = login.getCookie("refresh");
        assertThat(cookie.isHttpOnly()).isTrue();
        assertThat(cookie.getSecure()).isTrue();
        assertThat(login.getHeader("Set-Cookie")).contains("SameSite=Strict");
        assertThat(login.getContentAsString()).doesNotContain(cookie.getValue());

        assertThat(mvc.perform(post("/api/v1/auth/refresh").header("X-Client", "web").cookie(cookie))
                .andReturn().getResponse().getStatus()).isEqualTo(200);
        assertThat(mvc.perform(post("/api/v1/auth/refresh").cookie(cookie)).andReturn().getResponse().getStatus())
                .as("a hidden form on another website cannot send our header").isEqualTo(401);
    }

    // ---- guessing

    @Test
    void afterFiveWrongPasswordsEvenTheRightOneWaits() throws Exception {
        for (int i = 0; i < 5; i++) {
            assertThat(people.login(PHONE, WRONG, "thief").getStatus()).isEqualTo(401);
        }
        MockHttpServletResponse sixth = people.login(PHONE, PASSWORD, HER_PHONE);
        assertThat(sixth.getStatus()).isEqualTo(429);
        assertThat(read(sixth, "$.message")).contains("15 minutes").contains("reset your password");

        clock.advance(Duration.ofMinutes(15).plusSeconds(1));
        assertThat(people.login(PHONE, PASSWORD, HER_PHONE).getStatus()).isEqualTo(200);
    }

    @Test
    void manyGuessesAtTheSameMomentAreCountedToo() throws Exception {
        List<CompletableFuture<Integer>> guesses = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            guesses.add(CompletableFuture.supplyAsync(() -> {
                try {
                    return people.login(PHONE, WRONG, "thief").getStatus();
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }));
        }
        assertThat(guesses.stream().map(CompletableFuture::join).filter(status -> status == 401)).hasSize(5);
    }

    @Test
    void anUnknownNumberLooksTheSameAsAWrongPassword() throws Exception {
        for (int i = 0; i < 6; i++) {
            MockHttpServletResponse known = people.login(PHONE, WRONG, "thief");
            MockHttpServletResponse unknown = people.login("0799000000", WRONG, "thief");
            assertThat(known.getStatus()).isEqualTo(unknown.getStatus());
            assertThat(known.getContentAsString()).isEqualTo(unknown.getContentAsString());
        }
    }

    // ---- suspicious logins

    @Test
    void aNewPhoneNeedsOnlyThePassword() throws Exception {
        assertThat(people.login(PHONE, PASSWORD, "new phone").getStatus()).isEqualTo(200);
        assertThat(sms.messages()).isEmpty();
    }

    @Test
    void aNewDeviceAfterManyWrongTriesNeedsACode() throws Exception {
        fiveWrongTriesTwentyMinutesAgo();

        MockHttpServletResponse asked = people.login(PHONE, PASSWORD, "new phone");
        assertThat(asked.getStatus()).isEqualTo(202);
        assertThat(asked.getContentAsString()).contains("SMS_CODE").doesNotContain("accessToken");
        assertThat(people.login(PHONE, PASSWORD, HER_PHONE).getStatus()).as("her own phone is not bothered").isEqualTo(200);

        String challenge = read(asked, "$.challengeId");
        assertThat(finish(challenge, "000000").getStatus()).isEqualTo(400);
        MockHttpServletResponse done = finish(challenge, people.lastCode());
        assertThat(done.getStatus()).isEqualTo(200);
        assertThat(finish(challenge, people.lastCode()).getStatus()).as("a code works once").isEqualTo(400);
        assertThat(people.get("me", read(done, "$.accessToken")).getStatus()).isEqualTo(200);
    }

    @Test
    void aDeviceThatTriedOtherAccountsNeedsACode() throws Exception {
        for (int i = 2; i <= 4; i++) {
            people.login("071100000" + i, WRONG, "thief");
        }
        assertThat(people.login(PHONE, PASSWORD, "thief").getStatus()).isEqualTo(202);
    }

    // ---- forgotten password

    @Test
    void resetNeverSaysWhetherTheNumberHasAnAccount() throws Exception {
        MockHttpServletResponse known = people.post("auth/password-reset", null, "{\"phoneNumber\":\"0711000001\"}");
        MockHttpServletResponse unknown = people.post("auth/password-reset", null, "{\"phoneNumber\":\"0799000000\"}");
        assertThat(known.getStatus()).isEqualTo(202);
        assertThat(known.getContentAsString()).isEqualTo(unknown.getContentAsString());
        assertThat(sms.messages()).hasSize(1);

        assertThat(reset("0799000000", "123456", "a brand new password").getContentAsString())
                .isEqualTo(reset(PHONE, wrongCode(), "a brand new password").getContentAsString());
    }

    @Test
    void resetEndsEverySessionAndIsFollowedByACodeOnOtherDevices() throws Exception {
        people.post("auth/password-reset", null, "{\"phoneNumber\":\"0711000001\"}");
        assertThat(reset(PHONE, people.lastCode(), "password123").getStatus()).as("weak").isEqualTo(400);
        assertThat(reset(PHONE, people.lastCode(), "a brand new password").getStatus()).isEqualTo(204);

        assertThat(renew(refresh).getStatus()).isEqualTo(401);
        assertThat(people.login(PHONE, PASSWORD, HER_PHONE).getStatus()).isEqualTo(401);
        assertThat(people.login(PHONE, "a brand new password", "reset phone").getStatus()).isEqualTo(200);
        assertThat(people.login(PHONE, "a brand new password", "another phone").getStatus()).isEqualTo(202);
        clock.advance(Duration.ofHours(25));
        assertThat(people.login(PHONE, "a brand new password", "third phone").getStatus()).isEqualTo(200);
    }

    @Test
    void aBlockedPersonCanResetAndLogInAtOnce() throws Exception {
        for (int i = 0; i < 6; i++) people.login(PHONE, WRONG, "thief");
        people.post("auth/password-reset", null, "{\"phoneNumber\":\"0711000001\"}");
        reset(PHONE, people.lastCode(), "a brand new password");
        assertThat(people.login(PHONE, "a brand new password", "reset phone").getStatus()).isEqualTo(200);
    }

    @Test
    void noAnswerContainsAPasswordHash() throws Exception {
        String access = read(people.login(PHONE, PASSWORD, HER_PHONE), "$.accessToken");
        assertThat(people.get("me", access).getContentAsString()).doesNotContain("$2a$").doesNotContainIgnoringCase("password");
    }

    private void fiveWrongTriesTwentyMinutesAgo() throws Exception {
        for (int i = 0; i < 5; i++) people.login(PHONE, WRONG, "thief");
        clock.advance(Duration.ofMinutes(20));
    }

    private MockHttpServletResponse renew(String token) throws Exception {
        return people.post("auth/refresh", null, "{\"refreshToken\":\"%s\"}".formatted(token));
    }

    private MockHttpServletResponse finish(String challenge, String code) throws Exception {
        return people.post("auth/login/code", null, "{\"challengeId\":\"%s\",\"code\":\"%s\"}".formatted(challenge, code));
    }

    private MockHttpServletResponse reset(String phone, String code, String password) throws Exception {
        return people.post("auth/password-reset/confirm", null, """
                {"phoneNumber":"%s","code":"%s","newPassword":"%s","deviceId":"reset phone"}""".formatted(phone, code, password));
    }

    private String wrongCode() {
        return people.lastCode().equals("123456") ? "654321" : "123456";
    }
}
