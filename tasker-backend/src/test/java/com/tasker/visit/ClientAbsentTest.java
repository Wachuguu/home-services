package com.tasker.visit;

import com.tasker.payment.Ledger.Balance;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.UUID;

import static com.tasker.support.People.read;
import static org.assertj.core.api.Assertions.assertThat;

/** VISIT-03: help for a wasted trip, without letting anybody award the fee to themselves. */
class ClientAbsentTest extends VisitTestBase {

    @BeforeEach
    void onTheWay() throws Exception {
        minutesAfterTen(-60);
        setOff(AT_THE_DOOR);
        sms.reset();
    }

    private MockHttpServletResponse nobodyHere() throws Exception {
        return post("client-not-available", mary, "{\"location\":" + AT_THE_DOOR + "}");
    }

    private void reported() throws Exception {
        minutesAfterTen(0);
        assertThat(nobodyHere().getStatus()).isEqualTo(200);
        post("client-not-available/call-tapped", mary, null);
        minutesAfterTen(15);
        assertThat(post("client-not-available/submit", mary, null).getStatus()).isEqualTo(200);
    }

    private UUID caseId() {
        return db.queryForObject("SELECT id FROM cases WHERE job_id = ? AND kind = 'CLIENT_ABSENT'", UUID.class, job);
    }

    private MockHttpServletResponse decide(String body) throws Exception {
        return people.post("admin/cases/" + caseId() + "/decide", admin, body);
    }

    private int openCases() {
        return db.queryForObject("SELECT count(*) FROM cases WHERE job_id = ? AND status = 'OPEN'", Integer.class, job);
    }

    @Test
    void notBeforeTheBookedTimeAndNotWithoutSettingOff() throws Exception {
        minutesAfterTen(-1);
        assertThat(error(nobodyHere())).isEqualTo("TOO_EARLY");
        booked(2500, "FIXED");
        minutesAfterTen(1);
        assertThat(nobodyHere().getStatus()).as("never set off").isEqualTo(409);
        assertThat(db.queryForObject("SELECT count(*) FROM absence_reports", Integer.class)).isZero();
    }

    @Test
    void maryMustCallAndWaitFifteenMinutes() throws Exception {
        minutesAfterTen(0);
        assertThat(post("client-not-available", mary, "{\"location\":null}").getStatus()).as("asked for the location once").isEqualTo(409);
        assertThat(nobodyHere().getStatus()).isEqualTo(200);
        assertThat(nobodyHere().getStatus()).as("the same tap again").isEqualTo(200);
        assertThat(smsTo(AMINA)).contains("Mary is at the place").contains("start code");
        assertThat(sms.messages()).hasSize(1);
        assertThat(db.queryForList("SELECT result FROM location_checks WHERE moment = 'CLIENT_NOT_AVAILABLE'", String.class)).containsExactly("OK");
        assertThat(read(people.get("jobs/" + job, mary), "$.visit.absence.submitFrom")).isEqualTo("2027-01-06T07:15:00Z");

        minutesAfterTen(15);
        assertThat(error(post("client-not-available/submit", mary, null))).as("not without calling").isEqualTo("CALL_FIRST");
        minutesAfterTen(14 - 0);
        assertThat(post("client-not-available/call-tapped", mary, null).getStatus()).isEqualTo(200);
        assertThat(error(post("client-not-available/submit", mary, null))).isEqualTo("TOO_EARLY");
        minutesAfterTen(15);
        assertThat(post("client-not-available/submit", mary, null).getStatus()).isEqualTo(200);
        assertThat(post("client-not-available/submit", mary, null).getStatus()).as("again").isEqualTo(200);
        assertThat(openCases()).isEqualTo(1);
        assertThat(status()).as("only an admin ends it").isEqualTo("ON_THE_WAY");
        assertThat(balance().held()).isEqualTo(2500);
    }

    @Test
    void theAdminSeesHowLongMaryWaited() throws Exception {
        minutesAfterTen(2);
        nobodyHere();
        post("client-not-available/call-tapped", mary, null);
        minutesAfterTen(19);
        post("client-not-available/submit", mary, null);
        MockHttpServletResponse seen = people.get("admin/cases/" + caseId(), admin);
        assertThat(read(seen, "$.arrivedAt")).isEqualTo("2027-01-06T07:02:00Z");
        assertThat(read(seen, "$.leftAt")).isEqualTo("2027-01-06T07:19:00Z");
        assertThat(read(seen, "$.waitedMinutes")).isEqualTo("17");
        assertThat(read(seen, "$.awardKes")).as("for the trip").isEqualTo("300");
    }

    @Test
    void theRightCodeClosesTheReport() throws Exception {
        reported();
        assertThat(arrive(code(), AT_THE_DOOR).getStatus()).isEqualTo(200);
        assertThat(openCases()).isZero();
        assertThat(status()).isEqualTo("IN_PROGRESS");
        assertThat(post("client-not-available/submit", mary, null).getStatus()).isEqualTo(409);
    }

    @Test
    void theClientHasADayToAnswerFirst() throws Exception {
        reported();
        assertThat(error(decide("{\"outcome\":\"AWARD\",\"reason\":\"x\"}"))).isEqualTo("WAITING_FOR_ANSWER");
        assertThat(post("client-not-available/answer", mary, "{\"text\":\"x\"}").getStatus()).isEqualTo(403);
        assertThat(post("client-not-available/answer", amina, "{\"text\":\"\"}").getStatus()).isEqualTo(400);
        assertThat(post("client-not-available/answer", amina, "{\"text\":\"I was at home. Nobody knocked.\"}").getStatus()).isEqualTo(200);
        assertThat(people.get("admin/cases", admin).getContentAsString()).contains("Nobody knocked").contains("CLIENT_NOT_AVAILABLE");
        assertThat(people.get("jobs/" + job, mary).getContentAsString()).doesNotContain("Nobody knocked");
        assertThat(decide("{\"outcome\":\"REFUND\",\"reason\":\"No proof\"}").getStatus()).isEqualTo(200);
        assertThat(status()).isEqualTo("CANCELLED");
        assertThat(balance()).isEqualTo(new Balance(2500, 2500, 0, 0));
    }

    @ParameterizedTest
    @CsvSource({"FIXED, 2500, 300", "HOURLY, 800, 240", "QUOTE, 500, 500"})
    void anAdminCanAwardTheFee(String type, int price, int fee) throws Exception {
        at(clock.instant().minusSeconds(3600)); // back before the window, to book another job
        booked(price, type);
        minutesAfterTen(-60);
        setOff(AT_THE_DOOR);
        reported();
        minutesAfterTen(15 + 24 * 60);
        deadlines.run();
        assertThat(status()).as("a report stops the refund after a day").isEqualTo("ON_THE_WAY");
        assertThat(decide("{\"outcome\":\"AWARD\",\"reason\":\"No answer, location fits\"}").getStatus()).isEqualTo(200);
        assertThat(status()).isEqualTo("CANCELLED");
        assertThat(balance()).isEqualTo(new Balance(price, price - fee, 0, 0, fee));
    }

    @Test
    void bothCanAgreeToANewTime() throws Exception {
        reported();
        String old = code();
        post("client-not-available/answer", amina, "{\"text\":\"Sorry, can Mary come on Friday?\"}");
        assertThat(decide("{\"outcome\":\"REBOOK\",\"reason\":\"Both agree\"}").getStatus()).as("no time").isEqualTo(400);
        assertThat(decide("{\"outcome\":\"REBOOK\",\"newTime\":\"2027-01-05T07:00:00Z\",\"reason\":\"Both agree\"}").getStatus()).as("the past").isEqualTo(400);
        assertThat(decide("{\"outcome\":\"REBOOK\",\"newTime\":\"2027-01-08T07:00:00Z\",\"reason\":\"Both agree\"}").getStatus()).isEqualTo(200);
        assertThat(status()).isEqualTo("BOOKED");
        assertThat(read(people.get("jobs/" + job, amina), "$.startsAt")).isEqualTo("2027-01-08T07:00:00Z");
        assertThat(balance().held()).isEqualTo(2500);
        assertThat(db.queryForObject("SELECT count(DISTINCT id) FROM visits WHERE job_id = ?", Integer.class, job)).as("a new visit has a new code").isEqualTo(2);
        assertThat(smsTo(AMINA)).contains(code()).contains("Fri 8 Jan, 10:00");
        assertThat(smsTo(MARY)).contains("Fri 8 Jan, 10:00").doesNotContain(code());
        assertThat(old).hasSize(4);
        assertThat(error(setOff(AT_THE_DOOR))).isEqualTo("TOO_EARLY");
    }

    @Test
    void ifBothBlameEachOtherAnAdminDecides() throws Exception {
        minutesAfterTen(20);
        nobodyHere();
        minutesAfterTen(31);
        assertThat(post("no-show", amina, null).getStatus()).isEqualTo(200);
        assertThat(status()).as("no refund by itself").isEqualTo("ON_THE_WAY");
        assertThat(openCases()).isEqualTo(1);
        assertThat(people.get("admin/cases", admin).getContentAsString()).contains("did not come");
        assertThat(decide("{\"outcome\":\"REFUND\",\"reason\":\"No call\"}").getStatus()).as("both have spoken, so no waiting").isEqualTo(200);
        assertThat(balance()).isEqualTo(new Balance(2500, 2500, 0, 0));
    }

    @Test
    void cancellingWhileAReportIsOpenLeavesOnlyTheFeeToTheAdmin() throws Exception {
        reported();
        assertThat(post("cancel", amina, "{\"shownRefund\":2200}").getStatus()).isEqualTo(200);
        assertThat(balance()).isEqualTo(new Balance(2500, 2200, 0, 300));
        assertThat(db.queryForList("SELECT kind FROM cases WHERE job_id = ? AND status = 'OPEN'", String.class, job)).containsExactly("LATE_FEE");
    }

    @Test
    void aReportNobodySentDoesNotStopTheRefundAfterADay() throws Exception {
        minutesAfterTen(0);
        nobodyHere();
        minutesAfterTen(24 * 60);
        deadlines.run();
        assertThat(status()).isEqualTo("CANCELLED");
        assertThat(balance()).isEqualTo(new Balance(2500, 2500, 0, 0));
    }

    @Test
    void onlyTheJobsProviderCanReport() throws Exception {
        minutesAfterTen(0);
        String body = "{\"location\":" + AT_THE_DOOR + "}", eve = people.verified("Eve", "0711000007", "PROVIDER");
        for (String step : new String[]{"client-not-available", "client-not-available/call-tapped", "client-not-available/submit"}) {
            assertThat(post(step, amina, body).getStatus()).isEqualTo(403);
            assertThat(post(step, admin, body).getStatus()).isEqualTo(403);
            assertThat(post(step, eve, body).getStatus()).isEqualTo(404);
        }
    }
}
