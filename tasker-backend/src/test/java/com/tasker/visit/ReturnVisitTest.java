package com.tasker.visit;

import com.tasker.payment.Ledger.Balance;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/** QUOTE-04: one return visit to buy parts, within 3 days of paying for the labour. */
class ReturnVisitTest extends WorkTestBase {

    /** Thursday at 10:00. The labour was paid on Wednesday shortly after 10:00. */
    private static final Instant THURSDAY = TEN.plus(Duration.ofDays(1));

    private MockHttpServletResponse propose(String token, Instant time) throws Exception {
        return post("return-visit", token, "{\"time\":\"" + time + "\"}");
    }

    private MockHttpServletResponse accept(String token, Instant time) throws Exception {
        return post("return-visit/accept", token, "{\"time\":\"" + time + "\"}");
    }

    private void agreed() throws Exception {
        labourPaid();
        assertThat(propose(mary, THURSDAY).getStatus()).isEqualTo(200);
        assertThat(accept(amina, THURSDAY).getStatus()).isEqualTo(200);
        assertThat(status()).isEqualTo("RETURN_DUE");
        sms.reset();
    }

    @Test
    void theReturnNeedsANewCodeAndTheMoneyStaysHeld() throws Exception {
        booked(500, "QUOTE");
        String old = code();
        at(TEN);
        arrive(old, AT_THE_DOOR);
        quote(3000);
        answer("approve", amina, null);
        payDue(2500);
        propose(mary, THURSDAY);
        assertThat(steps(amina)).contains("AGREE_RETURN");
        assertThat(view(amina, "work.returnVisit.proposedFor")).isEqualTo(THURSDAY.toString());
        accept(amina, THURSDAY);
        assertThat(balance().held()).isEqualTo(3000);
        assertThat(view(amina, "startsAt")).isEqualTo(THURSDAY.toString());
        assertThat(smsTo(AMINA)).contains(code());
        at(THURSDAY.minus(Duration.ofMinutes(60)));
        assertThat(setOff(AT_THE_DOOR).getStatus()).isEqualTo(200);
        assertThat(status()).isEqualTo("RETURN_DUE");
        assertThat(steps(mary)).doesNotContain("SET_OFF");
        if (!code().equals(old)) {
            assertThat(arrive(old, AT_THE_DOOR).getStatus()).isEqualTo(400);
        }
        assertThat(arrive(code(), AT_THE_DOOR).getStatus()).isEqualTo(200);
        assertThat(status()).isEqualTo("IN_PROGRESS");
        assertThat(propose(mary, THURSDAY.plus(Duration.ofHours(5))).getStatus()).as("only once").isEqualTo(409);
    }

    @Test
    void onlyWithin3DaysOfPaying() throws Exception {
        labourPaid();
        Instant paidAt = clock.instant();
        assertThat(propose(mary, paidAt.plus(Duration.ofDays(3)).plusSeconds(1)).getStatus()).isEqualTo(400);
        assertThat(propose(mary, paidAt.minusSeconds(60)).getStatus()).isEqualTo(400);
        assertThat(propose(mary, paidAt.plus(Duration.ofDays(3))).getStatus()).isEqualTo(200);
    }

    @Test
    void onlyOnQuoteJobs() throws Exception {
        started(2500, "FIXED");
        assertThat(propose(mary, THURSDAY).getStatus()).isEqualTo(409);
    }

    @Test
    void theClientDecidesWhetherAReturnIsNeeded() throws Exception {
        labourPaid();
        assertThat(propose(amina, THURSDAY).getStatus()).isEqualTo(409);
        propose(mary, THURSDAY);
        assertThat(accept(mary, THURSDAY).getStatus()).isEqualTo(409);
        assertThat(accept(amina, THURSDAY.plusSeconds(3600)).getStatus()).as("another time than shown").isEqualTo(409);
        assertThat(post("return-visit/decline", amina, null).getStatus()).isEqualTo(200);
        assertThat(status()).isEqualTo("IN_PROGRESS");
        assertThat(accept(amina, THURSDAY).getStatus()).isEqualTo(409);
    }

    @Test
    void theDateMovesOnceAndOnlyIfBothAgree() throws Exception {
        agreed();
        Instant friday = THURSDAY.plus(Duration.ofDays(1)), later = friday.plus(Duration.ofHours(3));
        assertThat(propose(amina, friday).getStatus()).isEqualTo(200);
        assertThat(view(amina, "startsAt")).isEqualTo(THURSDAY.toString());
        assertThat(accept(amina, friday).getStatus()).isEqualTo(409);
        assertThat(accept(mary, friday).getStatus()).isEqualTo(200);
        assertThat(view(amina, "startsAt")).isEqualTo(friday.toString());
        assertThat(error(propose(mary, later))).isEqualTo("MOVED_ONCE");
        assertThat(steps(mary)).doesNotContain("PROPOSE_RETURN");
    }

    @ParameterizedTest
    @CsvSource({"no-parts", "cancel"})
    void withoutPartsTheLabourGoesBackAndTheFeeStays(String how) throws Exception {
        agreed();
        assertThat(com.tasker.support.People.read(people.get("jobs/" + job + "/cancel-preview", amina), "$.refundKes")).isEqualTo("2500");
        assertThat(post(how, amina, "{\"shownRefund\":2500}").getStatus()).isEqualTo(200);
        assertThat(status()).isEqualTo("COMPLETED");
        assertThat(balance()).isEqualTo(new Balance(3000, 2500, 0, 0, 500));
        assertThat(people.get("jobs/" + job + "/code", amina).getStatus()).isEqualTo(409);
    }

    @ParameterizedTest(name = "{0}: {1}")
    @CsvSource({"REFUND, CANCELLED, 3000, 0", "AWARD, COMPLETED, 2500, 500"})
    void ifTheProviderDoesNotReturnAnAdminDecidesOnTheFee(String outcome, String end, int refund, int provider) throws Exception {
        agreed();
        at(THURSDAY.plus(Duration.ofMinutes(29)));
        assertThat(post("no-show", amina, null).getStatus()).isEqualTo(409);
        at(THURSDAY.plus(Duration.ofMinutes(30)));
        assertThat(post("no-show", amina, null).getStatus()).isEqualTo(200);
        assertThat(status()).isEqualTo("AWAITING_CONFIRMATION");
        assertThat(balance()).isEqualTo(new Balance(3000, 2500, 0, 500));
        assertThat(decide("RETURN_FAILED", outcome).getStatus()).isEqualTo(200);
        assertThat(status()).isEqualTo(end);
        assertThat(balance()).isEqualTo(new Balance(3000, refund, 0, 0, provider));
    }

    @Test
    void ifTheClientIsNotThereTheyCanStillAnswer() throws Exception {
        agreed();
        at(THURSDAY);
        assertThat(post("client-not-available", mary, "{\"location\":" + AT_THE_DOOR + "}").getStatus()).as("not before setting off").isEqualTo(409);
        setOff(AT_THE_DOOR);
        assertThat(post("client-not-available", mary, "{\"location\":" + AT_THE_DOOR + "}").getStatus()).isEqualTo(200);
        post("client-not-available/call-tapped", mary, null);
        at(THURSDAY.plus(Duration.ofMinutes(15)));
        assertThat(post("client-not-available/submit", mary, null).getStatus()).isEqualTo(200);
        assertThat(status()).isEqualTo("AWAITING_CONFIRMATION");
        assertThat(balance()).isEqualTo(new Balance(3000, 2500, 0, 500));
        assertThat(decide("RETURN_FAILED", "AWARD").getStatus()).as("the client has 24 hours").isEqualTo(409);
        assertThat(view(amina, "visit.absence.answered")).isEqualTo("false");
        assertThat(post("client-not-available/answer", amina, "{\"text\":\"I was at home\"}").getStatus()).isEqualTo(200);
        assertThat(cases("RETURN_FAILED")).isEqualTo(1);
        assertThat(cases("CLIENT_ABSENT")).isZero();
        assertThat(decide("RETURN_FAILED", "REFUND").getStatus()).isEqualTo(200);
        assertThat(balance().held()).isZero();
    }

    @Test
    void after3DaysItEndsByItself() throws Exception {
        agreed();
        Instant last = db.queryForObject("SELECT latest_at FROM return_visits WHERE job_id = ?", java.sql.Timestamp.class, job).toInstant();
        at(last.minusSeconds(1));
        workDeadlines.run();
        assertThat(status()).isEqualTo("RETURN_DUE");
        at(last);
        workDeadlines.run();
        assertThat(status()).isEqualTo("AWAITING_CONFIRMATION");
        assertThat(cases("RETURN_FAILED")).isEqualTo(1);
        assertThat(balance().refundsWaiting()).isEqualTo(2500);
    }

    @Test
    void anOpenChangeComesFirst() throws Exception {
        labourPaid();
        change(mary, true, "type", "EXTRA_LABOUR", "labour", "500", "reason", "More pipe");
        assertThat(error(propose(mary, THURSDAY))).isEqualTo("CHANGE_OPEN");
    }
}
