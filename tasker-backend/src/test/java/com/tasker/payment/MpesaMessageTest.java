package com.tasker.payment;

import com.tasker.job.JobDeadlines;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;
import java.util.UUID;

import static com.tasker.support.People.read;
import static org.assertj.core.api.Assertions.assertThat;

/** PAY-03 and PAY-04: forged, late, repeated and missing messages. Only our own question to M-Pesa confirms a payment. */
class MpesaMessageTest extends PaymentTestBase {

    @Autowired JobDeadlines deadlines;

    @Test
    void aConfirmedPaymentBooksTheJob() throws Exception {
        payAndConfirm("RCPT1");
        assertThat(jobStatus()).isEqualTo("BOOKED");
        assertThat(state()).isEqualTo("PAID");
        assertThat(read(people.get("jobs/" + job + "/payments", amina), "$.payments[0].receipt")).isEqualTo("RCPT1");
        assertThat(read(people.get("jobs/" + job + "/payments", amina), "$.chargeId")).isNull();
        assertThat(balance()).isEqualTo(new Ledger.Balance(2500, 0, 0, 2500));
        assertThat(sms.messages()).extracting("phoneNumber").containsExactlyInAnyOrder("+254711000001", "+254711000002");
        assertThat(sms.messages().toString()).as("phone numbers and places are in the app only").doesNotContain("Olekasasi", "0711");
        assertThat(pay().getStatus()).as("nothing left to pay").isEqualTo(409);
    }

    @ParameterizedTest
    @ValueSource(strings = {"stk", "transfer", "transfer-timeout", "transfer-check", "nonsense"})
    void anUnknownTokenGets404AndChangesNothing(String kind) throws Exception {
        pay();
        mpesa.truth(prompt().id(), new PaymentCheck.Paid());
        int before = db.queryForObject("SELECT count(*) FROM mpesa_inbox", Integer.class);
        assertThat(message(kind, "guess", paidMessage(prompt().id(), 2500, "FAKE1"))).isEqualTo(404);
        if (!kind.equals("stk")) {
            assertThat(message(kind, prompt().token(), paidMessage(prompt().id(), 2500, "FAKE1"))).as("the right token at the wrong address").isEqualTo(404);
        }
        checks.run();
        assertThat(jobStatus()).isEqualTo("ACCEPTED");
        assertThat(db.queryForObject("SELECT count(*) FROM mpesa_inbox", Integer.class)).isEqualTo(before);
    }

    @Test
    void aMessageAloneConfirmsNothing() throws Exception {
        pay();
        assertThat(message("stk", prompt().token(), paidMessage(prompt().id(), 2500, "FAKE1"))).isEqualTo(200);
        pass(Duration.ofMinutes(2));
        assertThat(jobStatus()).isEqualTo("ACCEPTED");
        assertThat(balance().received()).isZero();
        assertThat(people.get("jobs/" + job + "/payments", amina).getContentAsString()).as("not shown as a receipt").doesNotContain("FAKE1");
        mpesa.truth(prompt().id(), new PaymentCheck.Failed("1032"));
        pass(Duration.ofMinutes(10));
        assertThat(state()).isEqualTo("FAILED");
    }

    @ParameterizedTest
    @ValueSource(strings = {"amount", "checkout"})
    void aMessageThatDoesNotFitGoesToAnAdminAndNeverBooks(String wrong) throws Exception {
        pay();
        mpesa.truth(prompt().id(), new PaymentCheck.Paid());
        message("stk", prompt().token(), wrong.equals("amount") ? paidMessage(prompt().id(), 5, "R5") : paidMessage("ws_CO_other", 2500, "R5"));
        pass(Duration.ofMinutes(3));
        assertThat(jobStatus()).isEqualTo("ACCEPTED");
        assertThat(state()).isEqualTo("REVIEW");
        assertThat(pay().getStatus()).as("no second prompt while we look into it").isEqualTo(200);

        // An admin asks M-Pesa again. The money really came, so it goes back in full. It is not used for the job.
        UUID payment = db.queryForObject("SELECT id FROM payment_attempts", UUID.class);
        String admin = adminToken();
        assertThat(people.get("admin/payments?status=REVIEW", admin).getContentAsString()).contains(payment.toString());
        assertThat(people.post("admin/payments/" + payment + "/recheck", admin, null).getStatus()).isEqualTo(202);
        checks.run();
        assertThat(jobStatus()).isEqualTo("ACCEPTED");
        assertThat(balance()).isEqualTo(new Ledger.Balance(2500, 2500, 0, 0));
    }

    @Test
    void oneReceiptCannotConfirmTwoPayments() throws Exception {
        payAndConfirm("RCPT1");
        job = testJob("ACCEPTED", aminaId, maryId);
        pay();
        mpesa.truth(prompt().id(), new PaymentCheck.Paid());
        message("stk", prompt().token(), paidMessage(prompt().id(), 2500, "RCPT1"));
        checks.run();
        assertThat(jobStatus()).isEqualTo("ACCEPTED");
        assertThat(state()).isEqualTo("REVIEW");
    }

    @Test
    void theSameMessageFiveTimesCountsOnce() throws Exception {
        pay();
        mpesa.truth(prompt().id(), new PaymentCheck.Paid());
        for (int i = 0; i < 5; i++) {
            assertThat(message("stk", prompt().token(), paidMessage(prompt().id(), 2500, "RCPT1"))).isEqualTo(200);
            checks.run();
        }
        assertThat(balance()).isEqualTo(new Ledger.Balance(2500, 0, 0, 2500));
        assertThat(sms.messages()).hasSize(2);
        assertThat(db.queryForObject("SELECT count(*) FROM refunds", Integer.class)).isZero();
    }

    @ParameterizedTest
    @ValueSource(ints = {5, 65, 119})
    void aLostMessageStillBooksWithinThreeMinutes(int paidAfterSeconds) throws Exception {
        pay();
        pass(Duration.ofSeconds(paidAfterSeconds));
        mpesa.truth(prompt().id(), new PaymentCheck.Paid());
        pass(Duration.ofSeconds(180 - paidAfterSeconds));
        assertThat(jobStatus()).isEqualTo("BOOKED");
        assertThat(state()).isEqualTo("PAID");
        assertThat(read(people.get("jobs/" + job + "/payments", amina), "$.payments[0].receipt")).as("receipt pending").isNull();
        message("stk", prompt().token(), paidMessage(prompt().id(), 2500, "LATE1"));
        assertThat(read(people.get("jobs/" + job + "/payments", amina), "$.payments[0].receipt")).isEqualTo("LATE1");
    }

    @Test
    void withoutACheckoutIdTheMessageTellsUsWhatToAsk() throws Exception {
        mpesa.nextAnswer(new GatewayResult.Unknown("lost"));
        pay();
        pass(Duration.ofMinutes(2));
        assertThat(state()).isEqualTo("CHECKING");
        confirm(prompt(), "RCPT1");
        assertThat(jobStatus()).isEqualTo("BOOKED");
    }

    @Test
    void afterADayWithoutAnAnswerAnAdminLooks() throws Exception {
        mpesa.nextAnswer(new GatewayResult.Unknown("lost"));
        pay();
        UUID payment = db.queryForObject("SELECT id FROM payment_attempts", UUID.class);
        String admin = adminToken();
        assertThat(people.post("admin/payments/" + payment + "/mark-failed", admin, "{\"reason\":\"Not on the statement\"}").getStatus())
                .as("too early").isEqualTo(409);
        later(Duration.ofHours(24));
        checks.run();
        assertThat(state()).isEqualTo("REVIEW");
        admin = tokenOf(db.queryForObject("SELECT id FROM users WHERE role = 'ADMIN'", UUID.class));
        assertThat(people.post("admin/payments/" + payment + "/mark-failed", admin, "{\"reason\":\" \"}").getStatus()).isEqualTo(400);
        assertThat(people.post("admin/payments/" + payment + "/mark-failed", admin, "{\"reason\":\"Not on the statement\"}").getStatus()).isEqualTo(204);
        assertThat(db.queryForObject("SELECT status FROM payment_attempts", String.class)).isEqualTo("FAILED");
        assertThat(db.queryForObject("SELECT count(*) FROM admin_actions WHERE target_id = ?", Integer.class, payment)).isEqualTo(1);
    }

    @Test
    void moneyThatComesTooLateGoesBackInFullOnce() throws Exception {
        later(Duration.ofMinutes(29));
        pay();
        later(Duration.ofMinutes(5));
        deadlines.run();
        assertThat(jobStatus()).isEqualTo("REQUESTED");
        sms.reset();
        for (int i = 0; i < 3; i++) confirm(prompt(), "LATE1");
        assertThat(jobStatus()).isEqualTo("REQUESTED");
        assertThat(balance()).isEqualTo(new Ledger.Balance(2500, 2500, 0, 0));
        assertThat(db.queryForList("SELECT amount_kes FROM refunds", Integer.class)).containsExactly(2500);
        assertThat(sms.messages()).singleElement().extracting("text").asString().contains("2,500").contains("back");
    }

    @Test
    void aFailedPaymentThatWentThroughAfterAllBooksAndTheSecondOneGoesBack() throws Exception {
        pay();
        var first = prompt();
        mpesa.truth(first.id(), new PaymentCheck.Failed("1037"));
        pass(Duration.ofSeconds(30));
        assertThat(state()).isEqualTo("FAILED");
        pay();
        var second = prompt();
        confirm(first, "ONE");
        assertThat(jobStatus()).isEqualTo("BOOKED");
        confirm(second, "TWO");
        assertThat(balance()).isEqualTo(new Ledger.Balance(5000, 2500, 0, 2500));
        assertThat(db.queryForObject("SELECT count(*) FROM payment_attempts WHERE applied", Integer.class)).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "[]", "{\"Body\":null}", "{\"Body\":{\"stkCallback\":{\"ResultCode\":\"x\"}}}", "not json"})
    void rubbishWithTheRightTokenDoesNoHarm(String body) throws Exception {
        pay();
        assertThat(message("stk", prompt().token(), body)).isLessThan(500);
        assertThat(jobStatus()).isEqualTo("ACCEPTED");
        assertThat(balance().received()).isZero();
    }
}
