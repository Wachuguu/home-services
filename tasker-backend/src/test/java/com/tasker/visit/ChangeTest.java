package com.tasker.visit;

import com.tasker.payment.Ledger.Balance;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static com.tasker.support.People.read;
import static org.assertj.core.api.Assertions.assertThat;

/** FIXED-01, HOUR-01 and QUOTE-03: extra work is agreed and paid first, or it does not happen. */
class ChangeTest extends WorkTestBase {

    private void bigger() throws Exception {
        started(2500, "FIXED");
        marysPrice("2 bedrooms", 4000);
        assertThat(change(mary, true, "type", "SIZE", "sizeId", "" + size("2 bedrooms")).getStatus()).isEqualTo(200);
    }

    // ---- fixed

    @Test
    void theClientPaysTheDifferenceOfThisProvidersOwnPrices() throws Exception {
        bigger();
        assertThat(view(amina, "work.change.dueKes")).isEqualTo("1500");
        assertThat(view(amina, "work.change.size")).isEqualTo("2 bedrooms");
        assertThat(view(mary, "work.change.youGetAfterKes")).isEqualTo("3600");
        assertThat(steps(amina)).contains("ANSWER_CHANGE", "CANCEL");
        assertThat(steps(mary)).doesNotContain("ANSWER_CHANGE", "SEND_CHANGE");
        assertThat(view(amina, "priceKes")).as("nothing changes yet").isEqualTo("2500");
        assertThat(answer("approve", amina, null).getStatus()).isEqualTo(200);
        assertThat(steps(amina)).contains("PAY");
        payDue(1500);
        assertThat(view(amina, "priceKes")).isEqualTo("4000");
        assertThat(view(amina, "size")).isEqualTo("2 bedrooms");
        assertThat(view(mary, "youGetKes")).isEqualTo("3600");
        assertThat(balance()).isEqualTo(new Balance(4000, 0, 0, 4000));
        assertThat(change("status")).isEqualTo("PAID");
        assertThat(smsTo(MARY)).contains("paid");
    }

    @Test
    void aPriceInTheRequestHasNoEffect() throws Exception {
        started(2500, "FIXED");
        marysPrice("2 bedrooms", 4000);
        change(mary, true, "type", "SIZE", "sizeId", "" + size("2 bedrooms"), "dueKes", "9000", "priceKes", "9000", "labour", "9000");
        assertThat(change("due_kes")).isEqualTo("1500");
    }

    @Test
    void aBiggerSizeNeedsAPhoto() throws Exception {
        started(2500, "FIXED");
        marysPrice("2 bedrooms", 4000);
        assertThat(change(mary, false, "type", "SIZE", "sizeId", "" + size("2 bedrooms")).getStatus()).isEqualTo(400);
    }

    @Test
    void aBiggerSizeIsRefusedMoreThan15MinutesAfterArriving() throws Exception {
        started(2500, "FIXED");
        marysPrice("2 bedrooms", 4000);
        minutesAfterTen(15);
        clock.advance(Duration.ofSeconds(1));
        var late = change(mary, true, "type", "SIZE", "sizeId", "" + size("2 bedrooms"));
        assertThat(late.getStatus()).isEqualTo(409);
        assertThat(error(late)).isEqualTo("TOO_LATE");
    }

    @Test
    void atExactly15MinutesItIsStillPossible() throws Exception {
        started(2500, "FIXED");
        marysPrice("2 bedrooms", 4000);
        minutesAfterTen(15);
        assertThat(change(mary, true, "type", "SIZE", "sizeId", "" + size("2 bedrooms")).getStatus()).isEqualTo(200);
    }

    @Test
    void withoutAnOwnPriceForThatSizeThereIsNothingToCharge() throws Exception {
        started(2500, "FIXED");
        assertThat(error(change(mary, true, "type", "SIZE", "sizeId", "" + size("2 bedrooms")))).isEqualTo("NO_PRICE");
    }

    @Test
    void theClientCanKeepThePaidSize() throws Exception {
        bigger();
        assertThat(answer("decline", amina, "{}").getStatus()).isEqualTo(200);
        assertThat(status()).isEqualTo("IN_PROGRESS");
        assertThat(view(amina, "priceKes")).isEqualTo("2500");
        assertThat(view(amina, "work.change")).isNull();
        assertThat(steps(amina)).doesNotContain("CANCEL");
        assertThat(balance()).isEqualTo(new Balance(2500, 0, 0, 2500));
    }

    @Test
    void orCancelWithTheLateFee() throws Exception {
        bigger();
        assertThat(read(people.get("jobs/" + job + "/cancel-preview", amina), "$.refundKes")).isEqualTo("2200");
        assertThat(post("cancel", amina, "{\"shownRefund\":2200}").getStatus()).isEqualTo(200);
        assertThat(status()).isEqualTo("CANCELLED");
        assertThat(balance()).isEqualTo(new Balance(2500, 2200, 0, 0, 300));
    }

    @Test
    void startedWorkCannotBeCancelledOtherwise() throws Exception {
        started(2500, "FIXED");
        assertThat(post("cancel", amina, "{\"shownRefund\":2200}").getStatus()).isEqualTo(409);
        assertThat(people.get("jobs/" + job + "/cancel-preview", amina).getStatus()).isEqualTo(409);
    }

    @Test
    void aSmallerSizeIsRefundedOnlyAfterBothAgree() throws Exception {
        started(4000, "FIXED");
        marysPrice("1 bedroom", 2500);
        db.update("UPDATE jobs SET size_id = ? WHERE id = ?", size("2 bedrooms"), job);
        assertThat(change(amina, false, "type", "SIZE", "sizeId", "" + size("1 bedroom")).getStatus()).isEqualTo(200);
        assertThat(balance()).isEqualTo(new Balance(4000, 0, 0, 4000));
        assertThat(answer("approve", amina, null).getStatus()).as("not by the one who asked").isEqualTo(409);
        assertThat(answer("approve", mary, null).getStatus()).isEqualTo(200);
        assertThat(balance()).isEqualTo(new Balance(4000, 1500, 0, 2500));
        assertThat(view(mary, "youGetKes")).isEqualTo("2250");
        assertThat(answer("approve", mary, null).getStatus()).as("the same tap again").isEqualTo(200);
        assertThat(balance().refundsWaiting()).isEqualTo(1500);
    }

    @Test
    void theClientCannotAskForABiggerSize() throws Exception {
        started(2500, "FIXED");
        marysPrice("2 bedrooms", 4000);
        assertThat(change(amina, true, "type", "SIZE", "sizeId", "" + size("2 bedrooms")).getStatus()).isEqualTo(400);
    }

    // ---- hourly

    @Test
    void extraHoursMoveTheEndOnlyAfterPaying() throws Exception {
        started(1600, "HOURLY");
        db.update("UPDATE jobs SET hours = 4, unit_price_kes = 400 WHERE id = ?", job);
        assertThat(view(amina, "work.paidUntil")).isEqualTo("2027-01-06T11:00:00Z");
        assertThat(change(mary, false, "type", "HOURS", "hours", "1").getStatus()).isEqualTo(200);
        answer("approve", amina, null);
        assertThat(view(amina, "work.paidUntil")).isEqualTo("2027-01-06T11:00:00Z");
        payDue(400);
        assertThat(view(amina, "work.paidUntil")).isEqualTo("2027-01-06T12:00:00Z");
        assertThat(view(mary, "youGetKes")).isEqualTo("1800");
    }

    @Test
    void neverMoreThan8HoursInAll() throws Exception {
        started(1600, "HOURLY");
        db.update("UPDATE jobs SET hours = 4, unit_price_kes = 400 WHERE id = ?", job);
        assertThat(change(mary, false, "type", "HOURS", "hours", "5").getStatus()).isEqualTo(400);
        assertThat(change(mary, false, "type", "HOURS", "hours", "0").getStatus()).isEqualTo(400);
        assertThat(change(mary, false, "type", "HOURS", "hours", "4").getStatus()).isEqualTo(200);
    }

    @Test
    void aChangeMustFitTheTypeOfJob() throws Exception {
        started(2500, "FIXED");
        assertThat(change(mary, false, "type", "HOURS", "hours", "1").getStatus()).isEqualTo(400);
        assertThat(change(mary, true, "type", "EXTRA_LABOUR", "labour", "500", "reason", "More pipe").getStatus()).isEqualTo(400);
    }

    // ---- extra labour on quote jobs

    @Test
    void extraLabourIsPaidFirst() throws Exception {
        labourPaid();
        assertThat(change(mary, true, "type", "EXTRA_LABOUR", "labour", "1000", "reason", "The pipe behind the wall leaks too").getStatus()).isEqualTo(200);
        answer("approve", amina, null);
        payDue(1000);
        assertThat(view(mary, "youGetKes")).isEqualTo("3600");
        assertThat(balance()).isEqualTo(new Balance(4000, 0, 0, 4000));
    }

    @Test
    void extraLabourNeedsAReasonAndAPhoto() throws Exception {
        labourPaid();
        assertThat(change(mary, false, "type", "EXTRA_LABOUR", "labour", "500", "reason", "More pipe").getStatus()).isEqualTo(400);
        assertThat(change(mary, true, "type", "EXTRA_LABOUR", "labour", "500").getStatus()).isEqualTo(400);
    }

    @Test
    void allExtrasTogetherStayWithinHalfOfTheFirstQuote() throws Exception {
        labourPaid();
        assertThat(change(mary, true, "type", "EXTRA_LABOUR", "labour", "1501", "reason", "More pipe").getStatus()).isEqualTo(400);
        change(mary, true, "type", "EXTRA_LABOUR", "labour", "1000", "reason", "More pipe");
        answer("approve", amina, null);
        payDue(1000);
        assertThat(change(mary, true, "type", "EXTRA_LABOUR", "labour", "501", "reason", "More pipe").getStatus()).isEqualTo(400);
        assertThat(change(mary, true, "type", "EXTRA_LABOUR", "labour", "500", "reason", "More pipe").getStatus()).isEqualTo(200);
    }

    // ---- what the app shows before sending

    @Test
    void theProviderSeesTheLimitsAndTheClientDoesNot() throws Exception {
        labourPaid();
        assertThat(view(mary, "work.limits.mostLabourKes")).isEqualTo("1500");
        assertThat(view(mary, "work.limits.commissionPercent")).isEqualTo("10");
        assertThat(view(mary, "work.limits.returnUntil")).isEqualTo(clock.instant().plus(Duration.ofDays(3)).toString());
        assertThat(view(amina, "work.limits")).isNull();
    }

    @Test
    void theLimitsFitTheTypeOfJob() throws Exception {
        started(2500, "FIXED");
        assertThat(view(mary, "work.limits.sizeUntil")).isEqualTo("2027-01-06T07:15:00Z");
        assertThat(view(mary, "work.limits.mostLabourKes")).isNull();
    }

    // ---- all changes

    @Test
    void onlyOneAtATime() throws Exception {
        bigger();
        marysPrice("3 bedrooms", 6000);
        assertThat(change(mary, true, "type", "SIZE", "sizeId", "" + size("2 bedrooms")).getStatus()).as("the same tap again").isEqualTo(200);
        assertThat(error(change(mary, true, "type", "SIZE", "sizeId", "" + size("3 bedrooms")))).isEqualTo("CHANGE_OPEN");
        assertThat(db.queryForObject("SELECT count(*) FROM changes", Integer.class)).isEqualTo(1);
    }

    @Test
    void theProviderCanTakeItBack() throws Exception {
        bigger();
        assertThat(answer("withdraw", amina, null).getStatus()).isEqualTo(409);
        assertThat(answer("withdraw", mary, null).getStatus()).isEqualTo(200);
        assertThat(change("status")).isEqualTo("WITHDRAWN");
        assertThat(answer("approve", amina, null).getStatus()).isEqualTo(409);
    }

    @Test
    void after30MinutesUnpaidItExpiresAndNothingChanged() throws Exception {
        bigger();
        answer("approve", amina, null);
        clock.advance(Duration.ofMinutes(30).minusSeconds(1));
        workDeadlines.run();
        assertThat(change("status")).isEqualTo("APPROVED");
        clock.advance(Duration.ofSeconds(1));
        workDeadlines.run();
        assertThat(change("status")).isEqualTo("EXPIRED");
        at(clock.instant());
        assertThat(view(amina, "priceKes")).isEqualTo("2500");
        assertThat(view(amina, "status")).isEqualTo("IN_PROGRESS");
        assertThat(db.queryForObject("SELECT count(*) FROM charges WHERE job_id = ? AND status = 'OPEN'", Integer.class, job)).isZero();
    }

    @Test
    void moneyForAClosedChangeGoesBackInFull() throws Exception {
        bigger();
        answer("approve", amina, null);
        askPhone();
        clock.advance(Duration.ofMinutes(34));
        workDeadlines.run();
        assertThat(change("status")).isEqualTo("EXPIRED");
        confirm();
        assertThat(balance()).isEqualTo(new Balance(4000, 1500, 0, 2500));
        assertThat(db.queryForObject("SELECT price_kes FROM jobs WHERE id = ?", Integer.class, job)).isEqualTo(2500);
    }

    @Test
    void aPaymentOnItsWayHoldsTheTimeLimitForAMoment() throws Exception {
        bigger();
        answer("approve", amina, null);
        clock.advance(Duration.ofMinutes(29));
        at(clock.instant());
        askPhone();
        clock.advance(Duration.ofMinutes(2));
        workDeadlines.run();
        assertThat(change("status")).isEqualTo("APPROVED");
        confirm();
        assertThat(change("status")).isEqualTo("PAID");
    }

    @Test
    void theClientCanChangeTheirMindBeforePaying() throws Exception {
        bigger();
        answer("approve", amina, null);
        assertThat(answer("decline", amina, "{}").getStatus()).isEqualTo(200);
        assertThat(db.queryForObject("SELECT count(*) FROM charges WHERE job_id = ? AND status = 'OPEN'", Integer.class, job)).isZero();
    }

    @Test
    void aStrangerSeesNothing() throws Exception {
        bigger();
        String zawadi = people.verified("Zawadi Otieno", "0711000003", "PROVIDER");
        assertThat(answer("approve", zawadi, null).getStatus()).isEqualTo(404);
        assertThat(change(zawadi, true, "type", "SIZE", "sizeId", "" + size("2 bedrooms")).getStatus()).isEqualTo(404);
        assertThat(people.get("jobs/" + job + "/photos/" + change("photo_id"), zawadi).getStatus()).isEqualTo(404);
        assertThat(people.get("jobs/" + job + "/photos/" + change("photo_id"), amina).getStatus()).isEqualTo(200);
    }
}
