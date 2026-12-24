package com.tasker.account;

import com.tasker.support.IntegrationTest;
import com.tasker.support.People;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.Duration;

import static com.tasker.support.People.read;
import static org.assertj.core.api.Assertions.assertThat;

/** ACC-01: joining is easy, and one phone number is one account. */
class SignUpTest extends IntegrationTest {

    @Test
    void servicesCanBeSeenWithoutAnAccount() throws Exception {
        assertThat(people.get("services", null).getStatus()).isEqualTo(200);
    }

    @Test
    void joiningNeedsNoCodeAndLogsIn() throws Exception {
        MockHttpServletResponse joined = people.register("Amina", "0711 000 001", "CLIENT");

        assertThat(joined.getStatus()).isEqualTo(201);
        assertThat(sms.messages()).isEmpty();
        MockHttpServletResponse me = people.get("me", read(joined, "$.accessToken"));
        assertThat(read(me, "$.phoneNumber")).isEqualTo("+254711000001");
        assertThat(read(me, "$.phoneVerified")).isEqualTo("false");
    }

    @ParameterizedTest
    @ValueSource(strings = {"0711000001", "+254711000001", "254711000001", "711000001", "0711-000-001"})
    void everyWayOfWritingANumberIsOneAccount(String written) throws Exception {
        people.register("Amina", "0711000001", "CLIENT");

        assertThat(people.register("Copy", written, "CLIENT").getStatus()).isEqualTo(409);
        assertThat(db.queryForObject("SELECT count(*) FROM users", Integer.class)).isEqualTo(1);
        assertThat(people.login(written, People.PASSWORD, "Amina phone").getStatus()).isEqualTo(200);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "12345", "0211000001", "+14155550123", "07110000011"})
    void otherNumbersAreRefused(String phone) throws Exception {
        assertThat(people.register("Amina", phone, "CLIENT").getStatus()).isEqualTo(400);
    }

    @Test
    void nobodyCanJoinAsAdmin() throws Exception {
        assertThat(people.register("Boss", "0711000001", "ADMIN").getStatus()).isEqualTo(400);
    }

    @ParameterizedTest
    @ValueSource(strings = {"short", "123456789", "password123", "PASSWORD123", "1234567890", "0711000001", "+254711000001"})
    void shortCommonOrObviousPasswordsAreRefused(String password) throws Exception {
        MockHttpServletResponse answer = people.register("Amina", "0711000001", "CLIENT", password);
        assertThat(answer.getStatus()).isEqualTo(400);
        assertThat(read(answer, "$.fields.password")).isNotBlank();
    }

    @ParameterizedTest
    @ValueSource(strings = {"onlysmallletters", "maziwa na mkate", "nywila ndefu ya siri 你好"})
    void longPasswordsNeedNoSymbols(String password) throws Exception {
        assertThat(people.register("Amina", "0711000001", "CLIENT", password).getStatus()).isEqualTo(201);
    }

    @Test
    void aCodeIsNeededOnceBeforeTheFirstBooking() throws Exception {
        String token = read(people.register("Amina", "0711000001", "CLIENT"), "$.accessToken");
        MockHttpServletResponse refused = people.post("jobs", token, booking());
        assertThat(refused.getStatus()).isEqualTo(409);
        assertThat(read(refused, "$.code")).isEqualTo("PHONE_NOT_VERIFIED");

        assertThat(people.post("me/phone/code", token, null).getStatus()).isEqualTo(202);
        assertThat(sms.messages().getLast().phoneNumber()).isEqualTo("+254711000001");
        assertThat(verify(token, people.lastCode())).isEqualTo(204);

        assertThat(people.post("jobs", token, booking()).getStatus()).isEqualTo(201);
        assertThat(people.post("jobs", token, booking()).getStatus()).isEqualTo(201);
        assertThat(sms.messages()).hasSize(1);
    }

    @Test
    void anOldCodeIsRefused() throws Exception {
        String token = tokenWithCodeSent();
        String code = people.lastCode();
        clock.advance(Duration.ofMinutes(5).plusSeconds(1));
        assertThat(verify(token, code)).isEqualTo(400);
    }

    @Test
    void afterFiveWrongTriesEvenTheRightCodeIsRefused() throws Exception {
        String token = tokenWithCodeSent();
        String code = people.lastCode();
        for (int i = 0; i < 5; i++) {
            assertThat(verify(token, code.equals("000000") ? "111111" : "000000")).isEqualTo(400);
        }
        assertThat(verify(token, code)).isEqualTo(400);
    }

    @Test
    void aCodeWorksOnceAndOnlyForItsOwner() throws Exception {
        String amina = tokenWithCodeSent();
        String code = people.lastCode();
        String eve = read(people.register("Eve", "0711000002", "CLIENT"), "$.accessToken");
        assertThat(verify(eve, code)).isEqualTo(400);
        assertThat(verify(amina, code)).isEqualTo(204);
        assertThat(verify(amina, code)).isNotEqualTo(400).isEqualTo(204); // already verified: nothing left to do
    }

    @Test
    void onlyThreeCodesAnHour() throws Exception {
        String token = tokenWithCodeSent();
        assertThat(people.post("me/phone/code", token, null).getStatus()).isEqualTo(202);
        assertThat(people.post("me/phone/code", token, null).getStatus()).isEqualTo(202);
        assertThat(people.post("me/phone/code", token, null).getStatus()).isEqualTo(429);
        assertThat(sms.messages()).hasSize(3);
        clock.advance(Duration.ofMinutes(61));
    }

    @Test
    void codesAreNeverStoredReadable() throws Exception {
        tokenWithCodeSent();
        assertThat(db.queryForList("SELECT * FROM codes").toString()).doesNotContain(people.lastCode());
    }

    private String tokenWithCodeSent() throws Exception {
        String token = read(people.register("Amina", "0711000001", "CLIENT"), "$.accessToken");
        people.post("me/phone/code", token, null);
        return token;
    }

    private int verify(String token, String code) throws Exception {
        return people.post("me/phone/verify", token, "{\"code\":\"%s\"}".formatted(code)).getStatus();
    }

    private String booking() {
        return """
                {"categoryId":%d,"title":"Clean two rooms","latitude":-1.39,"longitude":36.76}"""
                .formatted(db.queryForObject("SELECT id FROM services WHERE name = 'House cleaning'", Integer.class));
    }
}
