package com.tasker.visit;

import com.tasker.payment.Ledger;
import com.tasker.payment.Payouts;
import com.tasker.payment.Refunds;
import com.tasker.support.People;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

import static com.tasker.support.People.read;
import static org.assertj.core.api.Assertions.assertThat;

/** "I felt unsafe" (A-30). It goes only to our team. Nothing the provider can see may show that it was said. */
class SafetyTest extends WorkTestBase {

    private static final String UNSAFE = "{\"kind\":\"UNSAFE\",\"reason\":\"Shouted and blocked the door\"}";
    private static final String BOSS = "+254711000009";

    @Autowired Payouts payouts;

    private void finished() throws Exception {
        started(2500, "FIXED");
        at(TEN.plus(Duration.ofHours(3)));
        assertThat(form("finish", mary, true, Map.of()).getStatus()).isEqualTo(200);
        seen();
        sms.reset();
    }

    private void later(Duration time) {
        at(clock.instant().plus(time));
        workDeadlines.run();
        deadlines.run();
    }

    private void said() throws Exception {
        assertThat(post("problem", amina, UNSAFE).getStatus()).isEqualTo(200);
    }

    private String everythingMarySees() throws Exception {
        return people.get("jobs/" + job, mary).getContentAsString() + people.get("me/earnings", mary).getContentAsString();
    }

    private UUID caseId(String kind) {
        return db.queryForObject("SELECT id FROM cases WHERE job_id = ? AND kind = ? AND status = 'OPEN'", UUID.class, job, kind);
    }

    private MockHttpServletResponse decideOn(String kind, String body) throws Exception {
        return people.post("admin/cases/" + caseId(kind) + "/decide", admin, body);
    }

    private static String settle(int refund) {
        return "{\"outcome\":\"SETTLE\",\"refundKes\":" + refund + ",\"reason\":\"Client felt unsafe\"}";
    }

    @Test
    void theProviderSeesNoDifferenceAtAll() throws Exception {
        finished();
        String before = everythingMarySees();
        said();
        assertThat(everythingMarySees()).isEqualTo(before);
        assertThat(smsTo(MARY)).isEmpty();
        assertThat(smsTo(AMINA)).as("someone may be looking at that phone").isEmpty();
        assertThat(smsTo(BOSS)).as("our team at once, without details").contains("safety").doesNotContain("Shouted").doesNotContain("Amina");
        assertThat(form("evidence", amina, true, Map.of()).getStatus()).isEqualTo(200);
        assertThat(everythingMarySees()).isEqualTo(before);
        String photo = view(amina, "problem.mine[0].photoId");
        assertThat(people.get("jobs/" + job + "/photos/" + photo, mary).getStatus()).isEqualTo(404);
        assertThat(people.get("jobs/" + job + "/photos/" + photo, admin).getStatus()).isEqualTo(200);
        assertThat(form("evidence", mary, false, Map.of("text", "What is it?")).getStatus()).as("the same answer as without a report").isEqualTo(409);
    }

    @Test
    void theClientSeesThatWeHaveItAndCannotPayByMistake() throws Exception {
        finished();
        said();
        said();
        assertThat(cases("SAFETY")).isEqualTo(1);
        assertThat(view(amina, "problem.kind")).isEqualTo("UNSAFE");
        assertThat(steps(amina)).doesNotContain("CONFIRM");
        assertThat(post("confirm", amina, null).getStatus()).isEqualTo(409);
        sms.reset();
        later(Duration.ofHours(24));
        assertThat(smsTo(AMINA)).as("no 'is the work fine?'").doesNotContain("work by");
        assertThat(status()).isEqualTo("AWAITING_CONFIRMATION");
    }

    /** After 48 hours it looks exactly like the check of any new provider. */
    @Test
    void theHeldPayoutLooksLikeAnyOther() throws Exception {
        knownProvider();
        finished();
        said();
        later(Duration.ofHours(48));
        assertThat(payout()).isZero();
        assertThat(view(mary, "work.payday.underReview")).isEqualTo("true");
        assertThat(smsTo(MARY)).contains("under review").doesNotContainIgnoringCase("safe").doesNotContain("problem");
        assertThat(everythingMarySees()).doesNotContain("SAFETY").doesNotContain("UNSAFE").doesNotContain("OPEN_CASE").doesNotContain("Shouted");
        assertThat(decideOn("HELD_PAYOUT", settle(0)).getStatus()).as("the safety report comes first").isEqualTo(409);
    }

    @ParameterizedTest
    @CsvSource({"0, COMPLETED, 2250", "2500, CANCELLED, 0"})
    void theDecisionNeverTellsTheProviderWhy(int refund, String end, int gets) throws Exception {
        finished();
        said();
        later(Duration.ofHours(48));
        sms.reset();
        assertThat(decideOn("SAFETY", settle(refund)).getStatus()).isEqualTo(200);
        assertThat(status()).isEqualTo(end);
        assertThat(payout()).isEqualTo(gets);
        assertThat(cases("HELD_PAYOUT") + cases("SAFETY")).isZero();
        assertThat(smsTo(MARY)).isNotEmpty().doesNotContainIgnoringCase("safe").doesNotContainIgnoringCase("reason");
        assertThat(everythingMarySees()).doesNotContain("UNSAFE").doesNotContain("SAFETY").doesNotContain("Client felt unsafe").contains("\"canSayUnsafe\":false");
    }

    @Test
    void lookedIntoWithoutMoneyTheJobGoesOnAsBefore() throws Exception {
        knownProvider();
        finished();
        said();
        assertThat(decideOn("SAFETY", "{\"outcome\":\"NOTED\",\"reason\":\"Internal note\"}").getStatus()).isEqualTo(200);
        assertThat(people.get("jobs/" + job, amina).getContentAsString()).doesNotContain("Internal note");
        assertThat(post("confirm", amina, null).getStatus()).isEqualTo(200);
        assertThat(payout()).isEqualTo(2250);
    }

    @Test
    void itIsPossibleFromTheBookingUntilAfterThePayment() throws Exception {
        assertThat(view(amina, "canSayUnsafe")).isEqualTo("true");
        assertThat(view(mary, "canSayUnsafe")).isEqualTo("false");
        assertThat(post("problem", mary, UNSAFE).getStatus()).isEqualTo(403);
        assertThat(post("problem", people.verified("Eve Njeri", "0711000066", "CLIENT"), UNSAFE).getStatus()).isEqualTo(404);
        said();
        assertThat(status()).as("nothing changes on the provider's phone").isEqualTo("BOOKED");
        db.update("DELETE FROM cases");
        started(2500, "FIXED");
        assertThat(post("problem", amina, "{\"kind\":\"UNSAFE\"}").getStatus()).as("no typing needed").isEqualTo(200);
        assertThat(status()).isEqualTo("IN_PROGRESS");
        db.update("DELETE FROM cases");
        at(TEN.plus(Duration.ofHours(3)));
        form("finish", mary, true, Map.of());
        post("confirm", amina, null);
        said();
        payouts.run();
        assertThat(mpesa.requests("PAYOUT")).as("money that is not sent yet waits").isEmpty();
        assertThat(People.read(people.get("me/earnings", mary), "$.jobs[0].state")).isEqualTo("UNDER_REVIEW");
        decideOn("SAFETY", "{\"outcome\":\"NOTED\",\"reason\":\"Called\"}");
        payouts.run();
        assertThat(mpesa.requests("PAYOUT")).hasSize(1);
    }

    @Test
    void togetherWithAnOrdinaryProblemBothStayApart() throws Exception {
        finished();
        post("problem", amina, "{\"kind\":\"BROKEN\",\"reason\":\"The lamp\"}");
        said();
        assertThat(view(mary, "problem.kind")).isEqualTo("BROKEN");
        assertThat(form("evidence", amina, true, Map.of()).getStatus()).isEqualTo(200);
        assertThat(view(mary, "problem.theirs.length()")).as("counts as part of the safety report").isEqualTo("0");
        assertThat(form("evidence", mary, false, Map.of("text", "It was broken before")).getStatus()).isEqualTo(200);
        assertThat(everythingMarySees()).doesNotContain("UNSAFE").doesNotContain("Shouted");
    }

    @Test
    void itComesFirstInTheAdminsList() throws Exception {
        finished();
        said();
        assertThat(People.read(people.get("admin/queue", admin), "$[0].kind")).isEqualTo("SAFETY");
        assertThat(People.read(people.get("admin/cases/" + caseId("SAFETY"), admin), "$.note")).contains("Shouted");
        assertThat(people.get("admin/cases/" + caseId("SAFETY"), mary).getStatus()).isEqualTo(403);
    }

    @Test
    void anAdminCanWriteItDownAfterACall() throws Exception {
        finished();
        assertThat(people.post("admin/jobs/" + job + "/problem", admin, UNSAFE).getStatus()).isEqualTo(204);
        assertThat(cases("SAFETY")).isEqualTo(1);
        assertThat(smsTo(MARY)).isEmpty();
    }
}
