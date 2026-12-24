package com.tasker.visit;

import com.tasker.payment.Ledger.Balance;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.UUID;

import static com.tasker.support.People.read;
import static org.assertj.core.api.Assertions.assertThat;

/** BOOK-05 and VISIT-04: the cost of cancelling is known first, and nobody loses money for a visit that did not happen. */
class CancelTest extends VisitTestBase {

    private MockHttpServletResponse cancel(int shownRefund) throws Exception {
        return post("cancel", amina, "{\"shownRefund\":" + shownRefund + "}");
    }

    private String preview(String field) throws Exception {
        return read(people.get("jobs/" + job + "/cancel-preview", amina), "$." + field);
    }

    private String theCase() {
        return db.queryForObject("SELECT kind || ' ' || status FROM cases WHERE job_id = ?", String.class, job);
    }

    private MockHttpServletResponse decide(String token, String body) throws Exception {
        return people.post("admin/cases/" + db.queryForObject("SELECT id FROM cases WHERE job_id = ?", UUID.class, job) + "/decide", token, body);
    }

    @Test
    void beforeSettingOffEverythingComesBack() throws Exception {
        assertThat(preview("refundKes")).isEqualTo("2500");
        assertThat(preview("feeKes")).isEqualTo("0");
        assertThat(cancel(2500).getStatus()).isEqualTo(200);
        assertThat(status()).isEqualTo("CANCELLED");
        assertThat(balance()).isEqualTo(new Balance(2500, 2500, 0, 0));
        assertThat(cancel(2500).getStatus()).as("the same tap again").isEqualTo(200);
        assertThat(db.queryForObject("SELECT count(*) FROM refunds", Integer.class)).isEqualTo(1);
        assertThat(smsTo(MARY)).contains("cancelled");
        assertThat(smsTo(AMINA)).contains("2,500");
        assertThat(people.get("jobs/" + job + "/contact", amina).getStatus()).isEqualTo(409);
        assertThat(people.get("jobs/" + job + "/code", amina).getStatus()).isEqualTo(409);
    }

    @ParameterizedTest(name = "{0} at {1}: refund {2}, fee {3}")
    @CsvSource({"FIXED, 2500, 2200, 300", "FIXED, 800, 560, 240", "HOURLY, 1600, 1300, 300", "QUOTE, 500, 0, 500"})
    void afterSettingOffTheProviderGetsTheLateFee(String type, int price, int refund, int fee) throws Exception {
        booked(price, type);
        minutesAfterTen(-60);
        setOff(AT_THE_DOOR);
        assertThat(preview("refundKes")).isEqualTo("" + refund);
        assertThat(preview("feeKes")).isEqualTo("" + fee);
        assertThat(preview("adminDecides")).isEqualTo("false");
        assertThat(cancel(refund).getStatus()).isEqualTo(200);
        assertThat(status()).isEqualTo("CANCELLED");
        assertThat(balance()).isEqualTo(new Balance(price, refund, 0, 0, fee));
        assertThat(db.queryForObject("SELECT provider_id || ' ' || amount_kes || ' ' || status FROM payouts WHERE job_id = ?", String.class, job))
                .isEqualTo(maryId + " " + fee + " READY");
    }

    @Test
    void ifMarySetsOffInTheMeantimeTheNewAmountsAreShownFirst() throws Exception {
        minutesAfterTen(-60);
        setOff(AT_THE_DOOR);
        MockHttpServletResponse answer = cancel(2500);
        assertThat(answer.getStatus()).isEqualTo(409);
        assertThat(error(answer)).isEqualTo("REFUND_CHANGED");
        assertThat(read(answer, "$.message")).contains("2,200");
        assertThat(status()).isEqualTo("ON_THE_WAY");
        assertThat(post("cancel", amina, null).getStatus()).as("never without knowing the amount").isEqualTo(409);
        assertThat(cancel(2200).getStatus()).isEqualTo(200);
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = ';', value = {
            "set off from far away; " + THIRTY_KM_AWAY + "; -60; false", "set off without location; null; -60; false",
            "the booked time has passed; " + AT_THE_DOOR + "; 1; false", "Mary asked for it; " + AT_THE_DOOR + "; -60; true"})
    void whenTheFeeIsDoubtfulOnlyTheFeeWaitsForAnAdmin(String why, String location, int minutes, boolean asked) throws Exception {
        minutesAfterTen(-60);
        setOff(location);
        minutesAfterTen(minutes);
        assertThat(post("cancel", amina, "{\"shownRefund\":2200,\"providerAskedMe\":" + asked + "}").getStatus()).isEqualTo(200);
        assertThat(status()).isEqualTo("CANCELLED");
        assertThat(balance()).as("what is not in doubt goes back now").isEqualTo(new Balance(2500, 2200, 0, 300));
        assertThat(theCase()).isEqualTo("LATE_FEE OPEN");
        assertThat(decide(amina, "{\"outcome\":\"REFUND\",\"reason\":\"x\"}").getStatus()).isEqualTo(403);
        assertThat(decide(admin, "{\"outcome\":\"CANCEL\",\"reason\":\"x\"}").getStatus()).isEqualTo(409);
        assertThat(decide(admin, "{\"outcome\":\"REFUND\",\"reason\":\"Mary asked her to cancel\"}").getStatus()).isEqualTo(200);
        assertThat(balance()).isEqualTo(new Balance(2500, 2500, 0, 0));
        assertThat(decide(admin, "{\"outcome\":\"AWARD\",\"reason\":\"x\"}").getStatus()).as("once").isEqualTo(409);
    }

    @Test
    void anAdminCanAwardTheDoubtfulFee() throws Exception {
        minutesAfterTen(-60);
        setOff("null");
        cancel(2200);
        assertThat(decide(admin, "{\"outcome\":\"AWARD\",\"reason\":\"Mary showed the bus ticket\"}").getStatus()).isEqualTo(200);
        assertThat(balance()).isEqualTo(new Balance(2500, 2200, 0, 0, 300));
    }

    @Test
    void afterTheCodeCancellingIsRefused() throws Exception {
        minutesAfterTen(0);
        arrive(code(), AT_THE_DOOR);
        db.update("UPDATE jobs SET pricing_type = 'HOURLY', size_id = NULL, hours = 2 WHERE id = ?", job); // fixed jobs get "size is different" in Group 6
        assertThat(cancel(2500).getStatus()).isEqualTo(409);
        assertThat(people.get("jobs/" + job + "/cancel-preview", amina).getStatus()).isEqualTo(409);
    }

    @Test
    void fixedWorkCannotBeCancelledForFreeEither() throws Exception {
        minutesAfterTen(0);
        arrive(code(), AT_THE_DOOR);
        assertThat(cancel(2500).getStatus()).isEqualTo(409);
        assertThat(balance().held()).isEqualTo(2500);
    }

    // ---- the provider does not come

    @ParameterizedTest
    @CsvSource({"false", "true"})
    void theClientCanReportANoShowAfterThirtyMinutes(boolean setOff) throws Exception {
        if (setOff) {
            minutesAfterTen(-60);
            setOff(AT_THE_DOOR);
        }
        minutesAfterTen(29);
        assertThat(error(post("no-show", amina, null))).isEqualTo("TOO_EARLY");
        minutesAfterTen(30);
        assertThat(post("no-show", mary, null).getStatus()).isEqualTo(403);
        assertThat(post("no-show", amina, null).getStatus()).isEqualTo(200);
        assertThat(status()).isEqualTo("REQUESTED");
        assertThat(balance()).isEqualTo(new Balance(2500, 2500, 0, 0));
        assertThat(people.get("jobs/" + job, mary).getStatus()).as("Mary has no part in it any more").isEqualTo(404);
        assertThat(people.get("jobs/" + job + "/contact", mary).getStatus()).isEqualTo(404);
    }

    @ParameterizedTest
    @CsvSource({"false", "true"})
    void aProviderWhoWithdrawsCausesAFullRefund(boolean setOff) throws Exception {
        if (setOff) {
            minutesAfterTen(-60);
            setOff(AT_THE_DOOR);
        }
        assertThat(post("withdraw", mary, null).getStatus()).isEqualTo(204);
        assertThat(status()).isEqualTo("REQUESTED");
        assertThat(balance()).isEqualTo(new Balance(2500, 2500, 0, 0));
        assertThat(smsTo(AMINA)).contains("Mary can no longer come").contains("2,500");
    }

    @Test
    void theNextProviderGetsANewCodeAndTheOldMoneyIsNotCounted() throws Exception {
        String old = code();
        UUID first = db.queryForObject("SELECT id FROM visits WHERE job_id = ?", UUID.class, job);
        post("withdraw", mary, null);
        db.update("UPDATE jobs SET status = 'ACCEPTED', provider_id = ?, unit_price_kes = 2000, price_kes = 2000, commission_percent = 10, late_cancel_kes = 300, "
                + "late_cancel_percent = 30, pay_by = ? WHERE id = ?", maryId, java.sql.Timestamp.from(clock.instant().plusSeconds(600)), job);
        db.update("INSERT INTO charges (job_id, kind, amount_kes, status, created_at) VALUES (?, 'BOOKING', 2000, 'OPEN', now())", job);
        pay();
        assertThat(db.queryForObject("SELECT id FROM visits WHERE job_id = ? AND closed_at IS NULL", UUID.class, job)).isNotEqualTo(first);
        assertThat(preview("refundKes")).isEqualTo("2000");
        assertThat(cancel(2000).getStatus()).isEqualTo(200);
        assertThat(balance()).isEqualTo(new Balance(4500, 4500, 0, 0));
        assertThat(old).hasSize(4);
    }

    @Test
    void ifNobodyComesAndNobodySaysAnythingTheMoneyGoesBackAfterADay() throws Exception {
        minutesAfterTen(119);
        deadlines.run();
        assertThat(db.queryForObject("SELECT count(*) FROM cases", Integer.class)).isZero();
        minutesAfterTen(120);
        deadlines.run();
        deadlines.run();
        assertThat(theCase()).isEqualTo("NOBODY_ARRIVED OPEN");
        minutesAfterTen(24 * 60 - 1);
        deadlines.run();
        assertThat(status()).isEqualTo("BOOKED");
        minutesAfterTen(24 * 60);
        deadlines.run();
        assertThat(status()).isEqualTo("CANCELLED");
        assertThat(balance()).isEqualTo(new Balance(2500, 2500, 0, 0));
        assertThat(theCase()).isEqualTo("NOBODY_ARRIVED CLOSED");
    }

    @Test
    void arrivingLateClosesTheCase() throws Exception {
        minutesAfterTen(130);
        deadlines.run();
        arrive(code(), AT_THE_DOOR);
        assertThat(theCase()).isEqualTo("NOBODY_ARRIVED CLOSED");
        minutesAfterTen(25 * 60);
        deadlines.run();
        assertThat(status()).isEqualTo("IN_PROGRESS");
    }

    // ---- admins

    @Test
    void anAdminCancelsWithAReasonAndEverythingComesBack() throws Exception {
        String path = "admin/jobs/" + job + "/cancel";
        assertThat(people.post(path, amina, "{\"reason\":\"x\"}").getStatus()).isEqualTo(403);
        assertThat(people.post(path, admin, "{\"reason\":\"\"}").getStatus()).isEqualTo(400);
        assertThat(people.post(path, admin, "{\"reason\":\"Both asked by phone\"}").getStatus()).isEqualTo(200);
        assertThat(status()).isEqualTo("CANCELLED");
        assertThat(balance()).isEqualTo(new Balance(2500, 2500, 0, 0));
    }

    @Test
    void aLargeAmountNeedsASecondAdmin() throws Exception {
        booked(4000, "FIXED");
        MockHttpServletResponse asked = people.post("admin/jobs/" + job + "/cancel", admin, "{\"reason\":\"Both asked\"}");
        assertThat(asked.getStatus()).isEqualTo(202);
        assertThat(status()).isEqualTo("BOOKED");
        String approve = "admin/approvals/" + db.queryForObject("SELECT id FROM approvals WHERE job_id = ?", UUID.class, job) + "/approve";
        assertThat(people.post(approve, admin, "{\"reason\":\"me again\"}").getStatus()).as("not the same person").isEqualTo(403);
        String second = tokenOf(db.queryForObject("INSERT INTO users (full_name, phone_number, password_hash, role) VALUES ('Second', '+254711000019', 'x', 'ADMIN') RETURNING id", UUID.class));
        assertThat(people.post(approve, second, "{\"reason\":\"I agree\"}").getStatus()).isEqualTo(200);
        assertThat(status()).isEqualTo("CANCELLED");
        assertThat(balance()).isEqualTo(new Balance(4000, 4000, 0, 0));
    }

    @Test
    void withoutASecondAdminALargeAmountWaitsADay() throws Exception {
        booked(4000, "FIXED");
        people.post("admin/jobs/" + job + "/cancel", admin, "{\"reason\":\"Both asked\"}");
        assertThat(smsTo("+254711000009")).as("every admin hears about it").contains("4,000");
        assertThat(com.tasker.support.People.read(people.get("admin/approvals", admin), "$[0].runsAt")).as("the only admin sees when").isNotNull();
        at(clock.instant().plus(java.time.Duration.ofMinutes(24 * 60 - 1)));
        deadlines.run();
        assertThat(status()).isEqualTo("BOOKED");
        at(clock.instant().plus(java.time.Duration.ofMinutes(1)));
        deadlines.run();
        assertThat(status()).isEqualTo("CANCELLED");
        assertThat(balance()).isEqualTo(new Balance(4000, 4000, 0, 0));
    }

    @Test
    void aRefusedOrOutdatedDecisionDoesNothing() throws Exception {
        booked(4000, "FIXED");
        people.post("admin/jobs/" + job + "/cancel", admin, "{\"reason\":\"Both asked\"}");
        String path = "admin/approvals/" + db.queryForObject("SELECT id FROM approvals WHERE job_id = ?", UUID.class, job) + "/refuse";
        assertThat(people.post(path, amina, "{\"reason\":\"x\"}").getStatus()).isEqualTo(403);
        assertThat(people.post(path, admin, "{\"reason\":\"Wrong job\"}").getStatus()).isEqualTo(200);
        people.post("admin/jobs/" + job + "/cancel", admin, "{\"reason\":\"Again\"}");
        minutesAfterTen(0);
        arrive(code(), AT_THE_DOOR);
        deadlines.run();
        assertThat(status()).isEqualTo("IN_PROGRESS");
        assertThat(balance().held()).isEqualTo(4000);
        assertThat(db.queryForList("SELECT status FROM approvals WHERE job_id = ? ORDER BY asked_at, status DESC", String.class, job))
                .containsExactlyInAnyOrder("REFUSED", "NOT_POSSIBLE");
    }
}
