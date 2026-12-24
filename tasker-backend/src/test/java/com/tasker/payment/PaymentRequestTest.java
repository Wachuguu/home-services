package com.tasker.payment;

import com.tasker.job.JobDeadlines;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

import static com.tasker.support.People.read;
import static org.assertj.core.api.Assertions.assertThat;

/** PAY-01, PAY-02 and SYS-02: one prompt, the exact amount, and never a success that M-Pesa did not confirm. */
class PaymentRequestTest extends PaymentTestBase {

    @Autowired JobDeadlines deadlines;

    @Test
    void acceptedRequestIsWaitingNotPaid() throws Exception {
        MockHttpServletResponse answer = pay();
        assertThat(answer.getStatus()).isEqualTo(202);
        assertThat(read(answer, "$.state")).isEqualTo("ENTER_PIN");
        assertThat(prompt().amount()).as("the agreed price, not the 1 the app sent").isEqualTo(2500);
        assertThat(prompt().to()).isEqualTo("+254711000001");
        assertThat(state()).isEqualTo("ENTER_PIN");
        assertThat(jobStatus()).isEqualTo("ACCEPTED");
        assertThat(balance().received()).isZero();
        assertThat(answer.getContentAsString()).as("the secret stays between us and M-Pesa").doesNotContain(prompt().token());
        assertThat(db.queryForList("SELECT * FROM payment_attempts").toString()).doesNotContain(prompt().token());
    }

    @Test
    void refusedRequestIsAnErrorAndCanBeTriedAgain() throws Exception {
        mpesa.nextAnswer(new GatewayResult.Rejected("test"));
        assertThat(pay().getStatus()).isEqualTo(503);
        assertThat(state()).isEqualTo("FAILED");
        assertThat(pay().getStatus()).isEqualTo(202);
        assertThat(state()).isEqualTo("ENTER_PIN");
    }

    @Test
    void unclearAnswerIsCheckedAndNeverSentAgain() throws Exception {
        mpesa.nextAnswer(new GatewayResult.Unknown("test"));
        MockHttpServletResponse answer = pay();
        assertThat(answer.getStatus()).isEqualTo(202);
        assertThat(read(answer, "$.state")).isEqualTo("CHECKING");
        assertThat(read(pay(), "$.state")).isEqualTo("CHECKING");
        assertThat(mpesa.requests()).hasSize(1);
        assertThat(jobStatus()).isEqualTo("ACCEPTED");
    }

    @Test
    void tenTapsAtTheSameMomentSendOnePrompt() throws Exception {
        try (var threads = Executors.newFixedThreadPool(10)) {
            Callable<Integer> tap = () -> pay().getStatus();
            for (var result : threads.invokeAll(List.of(tap, tap, tap, tap, tap, tap, tap, tap, tap, tap))) {
                assertThat(result.get()).isIn(200, 202);
            }
        }
        assertThat(mpesa.requests()).hasSize(1);
    }

    @Test
    void theSameKeyGivesTheSamePayment() throws Exception {
        String first = read(pay("key"), "$.id");
        assertThat(read(pay("key"), "$.id")).isEqualTo(first);
        confirm(prompt(), "R1");
        assertThat(read(pay("key"), "$.state")).as("also after it was paid").isEqualTo("PAID");
        MockHttpServletResponse other = people.post("jobs/" + job + "/payments", amina,
                "{\"chargeId\":\"" + charge() + "\",\"phoneNumber\":\"0711000099\"}", "key");
        assertThat(other.getStatus()).isEqualTo(422);
        assertThat(mpesa.requests()).hasSize(1);
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = ';', value = {
            "no phone; {\"chargeId\":\"CHARGE\"}; 400",
            "a landline; {\"chargeId\":\"CHARGE\",\"phoneNumber\":\"020 123 456\"}; 400",
            "no charge; {\"phoneNumber\":\"0711000001\"}; 400",
            "another charge; {\"chargeId\":\"00000000-0000-0000-0000-000000000001\",\"phoneNumber\":\"0711000001\"}; 409"})
    void aBadRequestSendsNothing(String why, String body, int expected) throws Exception {
        assertThat(people.post("jobs/" + job + "/payments", amina, body.replace("CHARGE", charge().toString()), "k").getStatus()).isEqualTo(expected);
        assertThat(mpesa.requests()).isEmpty();
    }

    @Test
    void afterTheTimeToPayNothingIsSent() throws Exception {
        later(Duration.ofMinutes(30));
        assertThat(pay().getStatus()).isEqualTo(409);
        assertThat(mpesa.requests()).isEmpty();
    }

    @Test
    void afterAMinuteTheClientIsToldNotToPayAgain() throws Exception {
        pay();
        pass(Duration.ofSeconds(50));
        assertThat(state()).isEqualTo("ENTER_PIN");
        pass(Duration.ofSeconds(10));
        assertThat(state()).isEqualTo("CHECKING");
    }

    @Test
    void nothingElseHappensWhileAPaymentIsOnItsWay() throws Exception {
        pay();
        assertThat(read(people.post("jobs/" + job + "/cancel", amina, null), "$.code")).isEqualTo("PAYMENT_CHECKING");
        assertThat(read(people.post("jobs/" + job + "/withdraw", mary, null), "$.code")).isEqualTo("PAYMENT_CHECKING");
        assertThat(jobStatus()).isEqualTo("ACCEPTED");
        mpesa.truth(prompt().id(), new PaymentCheck.Failed("1032"));
        pass(Duration.ofSeconds(30));
        assertThat(people.post("jobs/" + job + "/cancel", amina, null).getStatus()).isEqualTo(200);
    }

    @Test
    void theDeadlineWaitsThreeMinutesForAPaymentOnItsWay() throws Exception {
        later(Duration.ofMinutes(29));
        pay();
        later(Duration.ofMinutes(3));
        deadlines.run();
        assertThat(jobStatus()).isEqualTo("ACCEPTED");
        later(Duration.ofMinutes(1));
        deadlines.run();
        assertThat(jobStatus()).isEqualTo("REQUESTED");
        assertThat(read(people.post("jobs/" + job + "/invitations", amina, "{\"providerId\":\"" + maryId + "\",\"shownPrice\":2500}"), "$.code"))
                .as("nobody new is asked until we know").isEqualTo("PAYMENT_CHECKING");
    }

    @Test
    void aPhoneCannotBeFloodedWithPrompts() throws Exception {
        int status = 0;
        for (int i = 0; i < 11; i++) {
            mpesa.nextAnswer(new GatewayResult.Rejected("test"));
            status = pay().getStatus();
        }
        assertThat(status).isEqualTo(429);
        assertThat(mpesa.requests()).hasSize(10);
    }

    @Test
    void aFailureSaysWhyInPlainWords() throws Exception {
        pay();
        mpesa.truth(prompt().id(), new PaymentCheck.Failed("1"));
        message("stk", prompt().token(), failedMessage(prompt().id(), 1));
        checks.run();
        MockHttpServletResponse now = people.get("jobs/" + job + "/payments", amina);
        assertThat(read(now, "$.payments[0].state")).isEqualTo("FAILED");
        assertThat(read(now, "$.payments[0].reason")).contains("not enough money");
        assertThat(read(now, "$.dueKes")).isEqualTo("2500");
    }
}
