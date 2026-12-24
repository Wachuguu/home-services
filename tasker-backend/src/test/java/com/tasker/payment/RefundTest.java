package com.tasker.payment;

import com.tasker.support.FakePaymentGateway.Request;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;
import java.util.UUID;

import static com.tasker.support.People.read;
import static org.assertj.core.api.Assertions.assertThat;

/** PAY-05 and PAY-06: money goes back once, to the phone that paid, and an unclear result is never sent again. */
class RefundTest extends PaymentTestBase {

    private String admin;

    @BeforeEach
    void anAdmin() {
        admin = adminToken();
    }

    /** The job was cancelled in the database, so this payment has nothing to pay for. */
    private void paidForNothing(String receipt) throws Exception {
        pay();
        db.update("UPDATE charges SET status = 'CLOSED' WHERE job_id = ?", job);
        db.update("UPDATE jobs SET status = 'CANCELLED' WHERE id = ?", job);
        confirm(prompt(), receipt);
        if (receipt == null) pass(Duration.ofSeconds(30));
        assertThat(refund()).isEqualTo("WAITING");
    }

    private String refund() throws Exception {
        return read(people.get("jobs/" + job + "/refunds", amina), "$[0].state");
    }

    private Request sent() {
        return mpesa.requests().stream().filter(r -> r.kind().equals("REVERSAL") || r.kind().equals("PAYOUT")).toList().getLast();
    }

    private long sentTimes() {
        return mpesa.requests().stream().filter(r -> r.kind().equals("REVERSAL") || r.kind().equals("PAYOUT")).count();
    }

    private static String result(int code, String ourId, String mpesaId) {
        return """
                {"Result":{"ResultType":0,"ResultCode":%d,"ResultDesc":"x","OriginatorConversationID":"%s","ConversationID":"%s","TransactionID":"BACK1"}}"""
                .formatted(code, ourId, mpesaId);
    }

    private static String about(String status) {
        return """
                {"Result":{"ResultType":0,"ResultCode":0,"ResultDesc":"x","OriginatorConversationID":"q","ConversationID":"q",
                "ResultParameters":{"ResultParameter":[{"Key":"DebitPartyName","Value":"x"},{"Key":"TransactionStatus","Value":"%s"},{"Key":"ReceiptNo","Value":"BACK1"}]}}}"""
                .formatted(status);
    }

    @Test
    void withAReceiptThePaymentIsReversed() throws Exception {
        paidForNothing("RCPT1");
        refunds.run();
        assertThat(sent().kind()).isEqualTo("REVERSAL");
        assertThat(sent().to()).isEqualTo("RCPT1");
        assertThat(sent().amount()).isEqualTo(2500);
        assertThat(refund()).isEqualTo("SENT");
        sms.reset();
        for (int i = 0; i < 5; i++) {
            assertThat(message("transfer", sent().token(), result(0, "whatever", sent().id()))).isEqualTo(200);
            refunds.run();
        }
        assertThat(refund()).isEqualTo("DONE");
        assertThat(balance()).isEqualTo(new Ledger.Balance(2500, 0, 2500, 0));
        assertThat(sentTimes()).isEqualTo(1);
        assertThat(sms.messages()).singleElement().extracting("text").asString().contains("2,500");
    }

    @Test
    void withoutAReceiptItGoesToThePhoneThatPaid() throws Exception {
        pay("k");
        db.update("UPDATE charges SET status = 'CLOSED' WHERE job_id = ?", job);
        db.update("UPDATE users SET phone_number = '+254711000077' WHERE id = ?", aminaId);
        confirm(prompt(), null);
        pass(Duration.ofSeconds(30));
        refunds.run();
        assertThat(sent().kind()).isEqualTo("PAYOUT");
        assertThat(sent().to()).as("not the number in the account").isEqualTo("+254711000001");
        message("transfer", sent().token(), result(0, sent().id(), "AG_x"));
        assertThat(refund()).isEqualTo("DONE");
    }

    @ParameterizedTest
    @ValueSource(strings = {"no answer", "timeout message", "silence"})
    void anUnclearRefundIsNeverSentAgainUntilMpesaSaysItFailed(String how) throws Exception {
        paidForNothing(null);
        if (how.equals("no answer")) mpesa.nextAnswer(new GatewayResult.Unknown("test"));
        refunds.run();
        if (how.equals("timeout message")) message("transfer-timeout", sent().token(), "{}");
        UUID id = UUID.fromString(read(people.get("jobs/" + job + "/refunds", amina), "$[0].id"));
        for (int i = 0; i < 24 * 6; i++) {
            later(Duration.ofMinutes(10));
            refunds.run();
        }
        admin = tokenOf(db.queryForObject("SELECT id FROM users WHERE role = 'ADMIN'", UUID.class));
        assertThat(sentTimes()).isEqualTo(1);
        assertThat(refund()).isEqualTo("DELAYED");
        assertThat(people.post("admin/refunds/" + id + "/retry", admin, "{\"reason\":\"again\"}").getStatus()).isEqualTo(409);

        assertThat(people.post("admin/refunds/" + id + "/recheck", admin, null).getStatus()).isEqualTo(202);
        refunds.run();
        Request question = mpesa.requests("QUESTION").getLast();
        assertThat(question.to()).isEqualTo(sent().id());
        message("transfer-check", question.token(), about("Processing"));
        assertThat(people.post("admin/refunds/" + id + "/retry", admin, "{\"reason\":\"again\"}").getStatus()).isEqualTo(409);

        people.post("admin/refunds/" + id + "/recheck", admin, null);
        refunds.run();
        message("transfer-check", mpesa.requests("QUESTION").getLast().token(), about("Failed"));
        String firstId = sent().id();
        assertThat(people.post("admin/refunds/" + id + "/retry", admin, "{\"reason\":\"M-Pesa says it failed\"}").getStatus()).isEqualTo(204);
        refunds.run();
        assertThat(sentTimes()).isEqualTo(2);
        assertThat(sent().id()).as("each try has its own ID").isNotEqualTo(firstId);
        assertThat(balance()).isEqualTo(new Ledger.Balance(2500, 2500, 0, 0));
    }


    @Test
    void ourOwnQuestionCanConfirmARefund() throws Exception {
        paidForNothing(null);
        refunds.run();
        for (int i = 0; i < 3; i++) {
            later(Duration.ofMinutes(10));
            refunds.run();
        }
        message("transfer-check", mpesa.requests("QUESTION").getLast().token(), about("Completed"));
        assertThat(refund()).isEqualTo("DONE");
        assertThat(balance()).isEqualTo(new Ledger.Balance(2500, 0, 2500, 0));
        message("transfer", sent().token(), result(1, sent().id(), "AG_x"));
        assertThat(refund()).as("done stays done").isEqualTo("DONE");
    }

    @Test
    void aRefusedRefundWaitsForAnAdmin() throws Exception {
        paidForNothing(null);
        mpesa.nextAnswer(new GatewayResult.Rejected("test"));
        refunds.run();
        refunds.run();
        assertThat(sentTimes()).isEqualTo(1);
        assertThat(refund()).isEqualTo("DELAYED");
        assertThat(people.get("admin/refunds?status=FAILED", admin).getContentAsString()).contains(job.toString());
        UUID id = UUID.fromString(read(people.get("jobs/" + job + "/refunds", amina), "$[0].id"));
        assertThat(people.post("admin/refunds/" + id + "/retry", amina, "{\"reason\":\"mine\"}").getStatus()).isEqualTo(403);
        people.post("admin/refunds/" + id + "/retry", admin, "{\"reason\":\"M-Pesa works again\"}");
        refunds.run();
        assertThat(refund()).isEqualTo("SENT");
    }

    @Test
    void aResultAboutSomethingElseChangesNothing() throws Exception {
        paidForNothing(null);
        refunds.run();
        assertThat(message("transfer", "guess", result(0, sent().id(), "AG"))).isEqualTo(404);
        message("transfer", sent().token(), result(0, "someone-else", "AG_other"));
        assertThat(refund()).isNotEqualTo("DONE");
        message("transfer", sent().token(), result(1, "someone-else", "AG_other"));
        refunds.run();
        assertThat(sentTimes()).isEqualTo(1);
        assertThat(balance().refunded()).isZero();
    }

    @Test
    void twoServersAtTheSameMomentSendOnce() throws Exception {
        paidForNothing(null);
        try (var threads = java.util.concurrent.Executors.newFixedThreadPool(4)) {
            java.util.concurrent.Callable<Object> run = () -> { refunds.run(); return null; };
            for (var result : threads.invokeAll(java.util.List.of(run, run, run, run))) result.get();
        }
        assertThat(sentTimes()).isEqualTo(1);
    }
}
