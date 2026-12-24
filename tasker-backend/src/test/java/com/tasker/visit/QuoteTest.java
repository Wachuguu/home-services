package com.tasker.visit;

import com.tasker.payment.Ledger.Balance;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/** QUOTE-01 and QUOTE-02: a price before the work, and a fair end when the client says no. */
class QuoteTest extends WorkTestBase {

    @Test
    void theFeeIsPartOfTheLabourPrice() throws Exception {
        started(500, "QUOTE");
        assertThat(status()).isEqualTo("INSPECTING");
        assertThat(view(mary, "work.limits.mostLabourKes")).isEqualTo("20000");
        assertThat(view(mary, "work.limits.answerMinutes")).isEqualTo("60");
        quote(3000);
        assertThat(view(amina, "work.change.labourKes")).isEqualTo("3000");
        assertThat(view(amina, "work.change.dueKes")).isEqualTo("2500");
        assertThat(view(mary, "work.change.youGetAfterKes")).isEqualTo("2700");
        assertThat(status()).isEqualTo("INSPECTING");
        answer("approve", amina, null);
        assertThat(status()).as("not before the money is there").isEqualTo("INSPECTING");
        payDue(2500);
        assertThat(status()).isEqualTo("IN_PROGRESS");
        assertThat(view(mary, "youGetKes")).isEqualTo("2700");
        assertThat(balance()).isEqualTo(new Balance(3000, 0, 0, 3000));
    }

    @Test
    void ifNothingMoreIsDueNoPaymentIsAsked() throws Exception {
        started(500, "QUOTE");
        quote(500);
        assertThat(answer("approve", amina, null).getStatus()).isEqualTo(200);
        assertThat(status()).isEqualTo("IN_PROGRESS");
        assertThat(mpesa.requests("PAYMENT")).as("only for the first job and the call-out fee").hasSize(2);
    }

    @ParameterizedTest(name = "KES {0}: {1}")
    @CsvSource({"499, 400", "500, 200", "20000, 200", "20001, 400"})
    void aQuoteStaysWithinTheLimits(int labour, int status) throws Exception {
        started(500, "QUOTE");
        assertThat(quote(labour).getStatus()).isEqualTo(status);
    }

    @Test
    void onlyAfterArriving() throws Exception {
        booked(500, "QUOTE");
        assertThat(quote(3000).getStatus()).isEqualTo(409);
    }

    @Test
    void oneRevisionIsAllowed() throws Exception {
        started(500, "QUOTE");
        quote(3000);
        String first = change("id");
        clock.advance(Duration.ofSeconds(5));
        assertThat(quote(3000).getStatus()).as("the same tap again").isEqualTo(200);
        assertThat(steps(mary)).contains("SEND_QUOTE");
        assertThat(quote(2800).getStatus()).isEqualTo(200);
        assertThat(steps(mary)).doesNotContain("SEND_QUOTE");
        assertThat(quote(2600).getStatus()).isEqualTo(409);
        assertThat(post("changes/" + first + "/approve", amina, null).getStatus()).as("the old one is gone").isEqualTo(409);
        answer("approve", amina, null);
        assertThat(quote(2700).getStatus()).as("not after the answer").isEqualTo(409);
        payDue(2300);
    }

    @Test
    void decliningNeedsAReasonAndKeepsTheFeeWithTheProvider() throws Exception {
        started(500, "QUOTE");
        quote(3000);
        assertThat(answer("decline", amina, "{\"visitConfirmed\":true}").getStatus()).isEqualTo(400);
        assertThat(answer("decline", amina, "{\"reason\":\"TOO_EXPENSIVE\",\"visitConfirmed\":true}").getStatus()).isEqualTo(200);
        assertThat(status()).isEqualTo("COMPLETED");
        assertThat(balance()).as("no commission").isEqualTo(new Balance(500, 0, 0, 0, 500));
        assertThat(payout()).isEqualTo(500);
    }

    @Test
    void withoutConfirmingTheVisitThe48HoursStart() throws Exception {
        started(500, "QUOTE");
        quote(3000);
        answer("decline", amina, "{\"reason\":\"TOO_EXPENSIVE\"}");
        assertThat(status()).isEqualTo("AWAITING_CONFIRMATION");
        assertThat(view(mary, "work.visitOnly")).isEqualTo("true");
        assertThat(view(mary, "youGetKes")).isEqualTo("500");
        assertThat(balance()).isEqualTo(new Balance(500, 0, 0, 500));
    }

    @Test
    void askingForCashGoesToAnAdminAtOnce() throws Exception {
        started(500, "QUOTE");
        quote(3000);
        answer("decline", amina, "{\"reason\":\"ASKED_FOR_CASH\"}");
        assertThat(cases("CASH_REQUEST")).isEqualTo(1);
        assertThat(decide("CASH_REQUEST", "AWARD").getStatus()).as("no money is decided here").isEqualTo(409);
        assertThat(decide("CASH_REQUEST", "NOTED").getStatus()).isEqualTo(200);
        assertThat(cases("CASH_REQUEST")).isZero();
        assertThat(balance().held()).isEqualTo(500);
    }

    @Test
    void after60MinutesWithoutPaymentTheVisitEnds() throws Exception {
        started(500, "QUOTE");
        quote(3000);
        clock.advance(Duration.ofMinutes(50));
        at(clock.instant());
        answer("approve", amina, null);
        clock.advance(Duration.ofMinutes(10).minusSeconds(1));
        workDeadlines.run();
        assertThat(status()).isEqualTo("INSPECTING");
        clock.advance(Duration.ofSeconds(1));
        workDeadlines.run();
        assertThat(status()).isEqualTo("AWAITING_CONFIRMATION");
        assertThat(change("status")).isEqualTo("EXPIRED");
        assertThat(balance()).isEqualTo(new Balance(500, 0, 0, 500));
    }

    @Test
    void withoutAQuoteAnAdminLooksAfterTwoHours() throws Exception {
        started(500, "QUOTE");
        minutesAfterTen(119);
        workDeadlines.run();
        assertThat(cases("NO_QUOTE")).isZero();
        minutesAfterTen(120);
        workDeadlines.run();
        workDeadlines.run();
        assertThat(cases("NO_QUOTE")).isEqualTo(1);
        assertThat(quote(3000).getStatus()).isEqualTo(200);
        assertThat(cases("NO_QUOTE")).as("it solved itself").isZero();
    }

    @ParameterizedTest(name = "{0}: {1}, refund {2}, provider {3}")
    @CsvSource({"REFUND, CANCELLED, 500, 0", "AWARD, COMPLETED, 0, 500"})
    void leavingWithoutAQuoteIsDecidedByAnAdmin(String outcome, String status, int refund, int provider) throws Exception {
        started(500, "QUOTE");
        assertThat(post("leave-without-quote", mary, "{\"text\":\"The valve is in a locked room\"}").getStatus()).isEqualTo(200);
        assertThat(decide("NO_QUOTE", outcome).getStatus()).isEqualTo(200);
        assertThat(status()).isEqualTo(status);
        assertThat(balance()).isEqualTo(new Balance(500, refund, 0, 0, provider));
    }

    @Test
    void manyDeclinedQuotesMakeOneCaseAndNoPunishment() throws Exception {
        java.util.UUID firstWithCase = null;
        for (int i = 1; i <= 6; i++) {
            started(500, "QUOTE");
            quote(3000);
            answer("decline", amina, "{\"reason\":\"TOO_EXPENSIVE\",\"visitConfirmed\":true}");
            if (i == 5) firstWithCase = job;
            clock.reset();
            at(clock.instant());
            assertThat(db.queryForObject("SELECT count(*) FROM cases WHERE kind = 'MANY_DECLINES'", Integer.class)).as("after " + i).isEqualTo(i < 5 ? 0 : 1);
        }
        assertThat(db.queryForObject("SELECT status FROM users WHERE id = ?", String.class, maryId)).isEqualTo("ACTIVE");
        job = firstWithCase;
        at(TEN.plus(Duration.ofHours(1)));
        assertThat(decide("MANY_DECLINES", "NOTED").getStatus()).as("also after the job is over").isEqualTo(200);
    }

    @Test
    void onlyTheRightPersonDoesEachStep() throws Exception {
        started(500, "QUOTE");
        assertThat(post("quote", amina, "{\"labour\":3000}").getStatus()).isEqualTo(403);
        quote(3000);
        assertThat(answer("approve", mary, null).getStatus()).isIn(403, 409);
        assertThat(answer("decline", mary, "{\"reason\":\"OTHER\"}").getStatus()).isIn(403, 409);
        assertThat(status()).isEqualTo("INSPECTING");
    }
}
