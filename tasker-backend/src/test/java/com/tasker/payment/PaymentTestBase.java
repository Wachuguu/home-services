package com.tasker.payment;

import com.tasker.support.FakePaymentGateway.Request;
import com.tasker.support.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.Duration;
import java.util.UUID;

import static com.tasker.support.People.read;
import static org.assertj.core.api.Assertions.assertThat;

/** Mary said yes to Amina's job for KES 2,500. */
abstract class PaymentTestBase extends IntegrationTest {

    @Autowired PaymentChecks checks;
    @Autowired Refunds refunds;
    @Autowired Ledger ledger;

    String amina, mary;
    UUID aminaId, maryId, job;

    @BeforeEach
    void maryAccepted() throws Exception {
        amina = people.verified("Amina Yusuf", "0711000001", "CLIENT");
        mary = people.verified("Mary Wanjiku", "0711000002", "PROVIDER");
        aminaId = UUID.fromString(read(people.get("me", amina), "$.id"));
        maryId = UUID.fromString(read(people.get("me", mary), "$.id"));
        job = testJob("ACCEPTED", aminaId, maryId);
        sms.reset();
    }

    MockHttpServletResponse pay(String key) throws Exception {
        return people.post("jobs/" + job + "/payments", amina, """
                {"chargeId":"%s","phoneNumber":"0711 000 001","amount":1}""".formatted(charge()), key);
    }

    MockHttpServletResponse pay() throws Exception {
        return pay(UUID.randomUUID().toString());
    }

    Ledger.Balance balance() {
        return ledger.of(job);
    }

    UUID charge() {
        return db.queryForObject("SELECT id FROM charges WHERE job_id = ? ORDER BY created_at DESC LIMIT 1", UUID.class, job);
    }

    /** What the client sees about the newest payment. */
    String state() throws Exception {
        return read(people.get("jobs/" + job + "/payments", amina), "$.payments[0].state");
    }

    String jobStatus() {
        return db.queryForObject("SELECT status FROM jobs WHERE id = ?", String.class, job);
    }

    Request prompt() {
        return mpesa.requests("PAYMENT").getLast();
    }

    /** M-Pesa's message after someone typed the PIN. */
    static String paidMessage(String checkoutId, int amount, String receipt) {
        return """
                {"Body":{"stkCallback":{"MerchantRequestID":"m-1","CheckoutRequestID":"%s","ResultCode":0,"ResultDesc":"ok",
                "CallbackMetadata":{"Item":[{"Name":"Amount","Value":%d.00},{"Name":"MpesaReceiptNumber","Value":"%s"},
                {"Name":"TransactionDate","Value":20270104090500},{"Name":"PhoneNumber","Value":254711000001}]}}}}"""
                .formatted(checkoutId, amount, receipt);
    }

    static String failedMessage(String checkoutId, int code) {
        return """
                {"Body":{"stkCallback":{"MerchantRequestID":"m-1","CheckoutRequestID":"%s","ResultCode":%d,"ResultDesc":"no"}}}"""
                .formatted(checkoutId, code);
    }

    int message(String kind, String token, String body) throws Exception {
        return people.post("hooks/mpesa/" + kind + "/" + token, null, body).getStatus();
    }

    /** The whole happy path of one payment. */
    void payAndConfirm(String receipt) throws Exception {
        assertThat(pay().getStatus()).isEqualTo(202);
        confirm(prompt(), receipt);
    }

    void confirm(Request prompt, String receipt) throws Exception {
        mpesa.truth(prompt.id(), new PaymentCheck.Paid());
        if (receipt != null) message("stk", prompt.token(), paidMessage(prompt.id(), 2500, receipt));
        checks.run();
    }

    /** Moves the clock without any checks. Logins last 15 minutes, so both log in again. */
    void later(Duration time) {
        clock.advance(time);
        amina = tokenOf(aminaId);
        mary = tokenOf(maryId);
    }

    /** Lets time pass the way it does on the server: the checks run every few seconds. */
    void pass(Duration time) {
        for (long left = time.toSeconds(); left > 0; left -= 10) {
            clock.advance(Duration.ofSeconds(Math.min(10, left)));
            checks.run();
        }
    }
}
