package com.tasker.visit;

import com.tasker.payment.GatewayResult;
import com.tasker.payment.Ledger;
import com.tasker.payment.MoneyCheck;
import com.tasker.payment.PaymentCheck;
import com.tasker.payment.Payouts;
import com.tasker.support.FakePaymentGateway.Request;
import com.tasker.support.People;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

import static com.tasker.support.People.read;
import static org.assertj.core.api.Assertions.assertThat;

/** PAY-06, PAY-07, ACC-03 and PROV-03: the provider is paid once, to the right phone, and every shilling is explained. */
class PayoutTest extends WorkTestBase {

    @Autowired Payouts payouts;
    @Autowired MoneyCheck check;

    /** Amina confirmed work for KES 2,500, so Mary gets 2,250. */
    private void confirmed() throws Exception {
        started(2500, "FIXED");
        at(TEN.plus(Duration.ofHours(3)));
        form("finish", mary, true, Map.of());
        assertThat(post("confirm", amina, null).getStatus()).isEqualTo(200);
        sms.reset();
    }

    private Request sent() {
        return mpesa.requests("PAYOUT").getLast();
    }

    private int times() {
        return mpesa.requests("PAYOUT").size();
    }

    private int message(String kind, String token, String body) throws Exception {
        return people.post("hooks/mpesa/" + kind + "/" + token, null, body).getStatus();
    }

    private static String result(int code, String ourId) {
        return "{\"Result\":{\"ResultType\":0,\"ResultCode\":" + code + ",\"ResultDesc\":\"x\",\"OriginatorConversationID\":\"" + ourId
                + "\",\"ConversationID\":\"AG\",\"TransactionID\":\"PAID1\"}}";
    }

    private static String about(String status) {
        return "{\"Result\":{\"ResultCode\":0,\"ResultParameters\":{\"ResultParameter\":[{\"Key\":\"TransactionStatus\",\"Value\":\"" + status
                + "\"},{\"Key\":\"ReceiptNo\",\"Value\":\"PAID1\"}]}}}";
    }

    private String earnings(String path) throws Exception {
        return read(people.get("me/earnings", mary), "$." + path);
    }

    private UUID payoutId() {
        return db.queryForObject("SELECT id FROM payouts WHERE job_id = ?", UUID.class, job);
    }

    private MockHttpServletResponse admins(String action) throws Exception {
        return people.post("admin/payouts/" + payoutId() + "/" + action, admin, "{\"reason\":\"Checked\"}");
    }

    private void wait(Duration time) {
        at(clock.instant().plus(time));
        payouts.run();
    }

    // ---- sending

    @Test
    void theProviderIsPaidOnce() throws Exception {
        confirmed();
        payouts.run();
        payouts.run();
        assertThat(sent().to()).isEqualTo(MARY);
        assertThat(sent().amount()).isEqualTo(2250);
        assertThat(balance()).isEqualTo(new Ledger.Balance(2500, 0, 0, 0, 2250, 250, 0));
        for (int i = 0; i < 5; i++) {
            assertThat(message("transfer", sent().token(), result(0, sent().id()))).isEqualTo(200);
            payouts.run();
        }
        assertThat(times()).isEqualTo(1);
        assertThat(balance()).isEqualTo(new Ledger.Balance(2500, 0, 0, 0, 0, 250, 2250));
        assertThat(sms.messages()).singleElement().extracting("text").asString().contains("2,250").contains("PAID1");
        assertThat(earnings("jobs[0].state")).isEqualTo("SENT");
        assertThat(earnings("jobs[0].receipt")).isEqualTo("PAID1");
    }

    @Test
    void serversAtTheSameMomentSendOnce() throws Exception {
        confirmed();
        try (var threads = Executors.newFixedThreadPool(4)) {
            Callable<Object> run = () -> { payouts.run(); return null; };
            for (var answer : threads.invokeAll(List.of(run, run, run, run))) answer.get();
        }
        assertThat(times()).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"no answer", "timeout message", "silence"})
    void anUnclearPayoutIsNeverSentAgainUntilMpesaSaysItFailed(String how) throws Exception {
        confirmed();
        if (how.equals("no answer")) mpesa.nextAnswer(new GatewayResult.Unknown("test"));
        payouts.run();
        if (how.equals("timeout message")) message("transfer-timeout", sent().token(), "{}");
        for (int i = 0; i < 60; i++) wait(Duration.ofMinutes(30));
        assertThat(times()).isEqualTo(1);
        assertThat(earnings("jobs[0].state")).isEqualTo("DELAYED");
        assertThat(admins("retry").getStatus()).isEqualTo(409);
        assertThat(admins("recheck").getStatus()).isEqualTo(202);
        payouts.run();
        assertThat(mpesa.requests("QUESTION").getLast().to()).isEqualTo(sent().id());
        message("transfer-check", mpesa.requests("QUESTION").getLast().token(), about("Failed"));
        assertThat(admins("retry").getStatus()).isEqualTo(204);
        payouts.run();
        assertThat(times()).isEqualTo(2);
        assertThat(balance().providerDue()).isEqualTo(2250);
    }

    @Test
    void onlyAdminsRetryAndNobodyTypesANumber() throws Exception {
        confirmed();
        mpesa.nextAnswer(new GatewayResult.Rejected("test"));
        payouts.run();
        assertThat(people.post("admin/payouts/" + payoutId() + "/retry", mary, "{\"reason\":\"mine\"}").getStatus()).isEqualTo(403);
        assertThat(people.post("admin/payouts/" + payoutId() + "/retry", admin, "{}").getStatus()).isEqualTo(400);
        assertThat(people.post("admin/payouts/" + payoutId() + "/retry", admin, "{\"reason\":\"ok\",\"phoneNumber\":\"0711000099\",\"amountKes\":9000}").getStatus()).isEqualTo(204);
        payouts.run();
        assertThat(sent().to()).isEqualTo(MARY);
        assertThat(sent().amount()).isEqualTo(2250);
        assertThat(read(people.get("admin/payouts?status=SENT", admin), "$[0].tries")).isEqualTo("2");
    }

    @Test
    void aLateFeeIsSentToo() throws Exception {
        minutesAfterTen(-60);
        setOff(AT_THE_DOOR);
        post("cancel", amina, "{\"shownRefund\":2200}");
        payouts.run();
        assertThat(sent().amount()).isEqualTo(300);
        assertThat(earnings("jobs[0].youGetKes")).isEqualTo("300");
        assertThat(earnings("jobs[0].commissionKes")).isEqualTo("0");
        assertThat(earnings("jobs[0].refundKes")).isEqualTo("2200");
    }

    // ---- another payout number

    private MockHttpServletResponse number(String token, String phone, String password, String code) throws Exception {
        return people.call(HttpMethod.PUT, "me/payout-number", token, "{\"phoneNumber\":\"" + phone + "\",\"password\":\"" + password + "\""
                + (code == null ? "" : ",\"code\":\"" + code + "\"") + "}");
    }

    private String codeFor(String phone) throws Exception {
        assertThat(number(mary, phone, People.PASSWORD, null).getStatus()).isEqualTo(202);
        var found = java.util.regex.Pattern.compile("code: (\\d{6})").matcher(smsTo(MARY));
        String code = null;
        while (found.find()) code = found.group(1);
        return code;
    }

    @Test
    void anotherNumberNeedsThePasswordAndACode() throws Exception {
        assertThat(number(amina, "0711000044", People.PASSWORD, null).getStatus()).as("only providers").isEqualTo(403);
        assertThat(number(mary, "0711000044", "wrong password", null).getStatus()).isEqualTo(400);
        assertThat(number(mary, "12", People.PASSWORD, null).getStatus()).isEqualTo(400);
        assertThat(smsTo(MARY)).isEmpty();
        String code = codeFor("0711000044");
        assertThat(smsTo(MARY)).as("says what the code does").contains("0711 ••• 044");
        assertThat(number(mary, "0711000044", People.PASSWORD, "000000".equals(code) ? "111111" : "000000").getStatus()).isEqualTo(400);
        assertThat(number(mary, "0711000044", "wrong password", code).getStatus()).isEqualTo(400);
        assertThat(number(mary, "0711000055", People.PASSWORD, code).getStatus()).as("the code is for the other number").isEqualTo(400);
        assertThat(earnings("payoutNumber")).isEqualTo("0711 ••• 002");
        sms.reset();
        assertThat(number(mary, "0711000044", People.PASSWORD, code).getStatus()).isEqualTo(200);
        assertThat(earnings("payoutNumber")).isEqualTo("0711 ••• 044");
        assertThat(smsTo(MARY)).as("the old number is told").contains("0711 ••• 044").contains("72 hours");
    }

    @Test
    void wrongPasswordsAreCounted() throws Exception {
        for (int i = 0; i < 5; i++) number(mary, "0711000044", "wrong password " + i, null);
        assertThat(number(mary, "0711000044", People.PASSWORD, null).getStatus()).isEqualTo(429);
    }

    @Test
    void nothingIsSentFor72HoursAfterANewNumber() throws Exception {
        confirmed();
        assertThat(number(mary, "0711000044", People.PASSWORD, codeFor("0711000044")).getStatus()).isEqualTo(200);
        payouts.run();
        wait(Duration.ofHours(72).minusSeconds(1));
        assertThat(times()).isZero();
        assertThat(earnings("jobs[0].state")).isEqualTo("NEW_NUMBER");
        wait(Duration.ofSeconds(1));
        assertThat(times()).isEqualTo(1);
        assertThat(sent().to()).isEqualTo("+254711000044");
    }

    // ---- earnings

    @Test
    void aNewProviderSeesZero() throws Exception {
        assertThat(people.get("me/earnings", amina).getStatus()).isEqualTo(403);
        assertThat(earnings("sentThisMonthKes")).isEqualTo("0");
        assertThat(earnings("jobs.length()")).as("nothing was finished").isEqualTo("0");
    }

    @Test
    void earningsFollowTheJob() throws Exception {
        started(2500, "FIXED");
        at(TEN.plus(Duration.ofHours(3)));
        form("finish", mary, true, Map.of());
        assertThat(earnings("jobs[0].state")).isEqualTo("WAITING_FOR_CLIENT");
        assertThat(earnings("jobs[0].until")).isEqualTo("2027-01-08T10:00:00Z");
        assertThat(earnings("jobs[0].paidKes")).isEqualTo("2500");
        assertThat(earnings("jobs[0].commissionKes")).isEqualTo("250");
        assertThat(earnings("jobs[0].youGetKes")).isEqualTo("2250");
        assertThat(earnings("jobs[0].size")).isEqualTo("1 bedroom");
        at(TEN.plus(Duration.ofHours(51)));
        workDeadlines.run();
        assertThat(earnings("jobs[0].state")).isEqualTo("UNDER_REVIEW");
        assertThat(earnings("jobs[0].until")).isEqualTo("2027-01-09T10:00:00Z");
        assertThat(earnings("jobs[0].newProvider")).isEqualTo("true");
        post("confirm", amina, null);
        assertThat(earnings("jobs[0].state")).isEqualTo("ON_ITS_WAY");
        payouts.run();
        message("transfer", sent().token(), result(0, sent().id()));
        assertThat(earnings("sentThisMonthKes")).isEqualTo("2250");
        assertThat(earnings("sentThisMonthJobs")).isEqualTo("1");
        at(clock.instant().plus(Duration.ofDays(30)));
        assertThat(earnings("sentThisMonthKes")).isEqualTo("0");
    }

    // ---- the nightly check

    private List<String> differences() {
        check.run();
        payouts.run();
        return db.queryForList("SELECT kind FROM differences ORDER BY kind", String.class);
    }

    @Test
    void aGoodDayHasNoDifferences() throws Exception {
        confirmed();
        payouts.run();
        message("transfer", sent().token(), result(0, sent().id()));
        assertThat(differences()).isEmpty();
        message("transfer-check", mpesa.requests("QUESTION").getLast().token(), about("Completed"));
        int questions = mpesa.requests("QUESTION").size();
        wait(Duration.ofHours(5));
        assertThat(mpesa.requests("QUESTION")).as("answered, so not asked again").hasSize(questions);
        assertThat(db.queryForObject("SELECT count(*) FROM differences", Integer.class)).isZero();
    }

    @Test
    void mpesaDoesNotKnowAPaymentWeCounted() throws Exception {
        mpesa.truth(mpesa.requests("PAYMENT").getLast().id(), new PaymentCheck.Failed("1032"));
        assertThat(differences()).containsExactly("PAYMENT");
        assertThat(differences()).as("listed once").containsExactly("PAYMENT");
        assertThat(read(people.get("admin/differences", admin), "$[0].jobId")).isEqualTo(job.toString());
        assertThat(people.get("admin/differences", mary).getStatus()).isEqualTo(403);
        String id = read(people.get("admin/differences", admin), "$[0].id");
        assertThat(people.post("admin/differences/" + id + "/close", admin, "{\"reason\":\"M-Pesa corrected it\"}").getStatus()).isEqualTo(204);
        assertThat(read(people.get("admin/differences", admin), "$.length()")).isEqualTo("0");
    }

    @Test
    void mpesaSaysThatADonePayoutFailed() throws Exception {
        confirmed();
        payouts.run();
        message("transfer", sent().token(), result(0, sent().id()));
        check.run();
        payouts.run();
        message("transfer-check", mpesa.requests("QUESTION").getLast().token(), about("Failed"));
        assertThat(differences()).containsExactly("PAYOUT");
        assertThat(times()).as("nothing is sent by itself").isEqualTo(1);
    }

    @Test
    void ourOwnRecordsMustAgree() throws Exception {
        db.update("UPDATE jobs SET status = 'COMPLETED' WHERE id = ?", job); // nobody got the money
        assertThat(differences()).containsExactly("STILL_HELD");
        db.update("UPDATE payment_attempts SET amount_kes = 2400 WHERE job_id = ?", job);
        assertThat(differences()).containsExactly("RECORDS", "STILL_HELD");
    }
}
