package com.tasker.visit;

import com.tasker.payment.Ledger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;

/** DONE-01 and DONE-02: the client confirms, or 48 hours pass and nothing stops the payout (docs/FLOWS.md, section 6). */
class ConfirmTest extends WorkTestBase {

    private void finishAfter(Duration work) throws Exception {
        at(TEN.plus(work));
        assertThat(form("finish", mary, true, Map.of()).getStatus()).isEqualTo(200);
    }

    /** Three hours of cleaning, by a known provider, and Amina opened the job. Nothing stops the payout. */
    private void finished() throws Exception {
        knownProvider();
        started(2500, "FIXED");
        finishAfter(Duration.ofHours(3));
        seen();
    }

    private void hoursAfterFinish(Duration time) {
        at(db.queryForObject("SELECT finished_at FROM jobs WHERE id = ?", java.sql.Timestamp.class, job).toInstant().plus(time));
        workDeadlines.run();
    }

    private void twoDaysLater() {
        hoursAfterFinish(Duration.ofHours(48));
    }

    private void heldBecause(String reason) {
        assertThat(status()).isEqualTo("AWAITING_CONFIRMATION");
        assertThat(payout()).isZero();
        assertThat(db.queryForObject("SELECT reasons FROM cases WHERE job_id = ? AND kind = 'HELD_PAYOUT' AND status = 'OPEN'", String.class, job)).isEqualTo(reason);
    }

    private void paidOrHeld(boolean held, String reason) {
        if (held) heldBecause(reason);
        else assertThat(status()).isEqualTo("COMPLETED");
    }

    // ---- the client confirms

    @Test
    void confirmingPaysTheProviderOnce() throws Exception {
        started(2500, "FIXED");
        assertThat(post("confirm", amina, null).getStatus()).as("the work is not finished").isEqualTo(409);
        finishAfter(Duration.ofHours(3));
        assertThat(steps(amina)).contains("CONFIRM", "REPORT_PROBLEM");
        assertThat(post("confirm", mary, null).getStatus()).isEqualTo(403);
        assertThat(post("confirm", admin, null).getStatus()).isEqualTo(403);
        assertThat(post("confirm", people.verified("Eve Njeri", "0711000066", "CLIENT"), null).getStatus()).isEqualTo(404);
        assertThat(payout()).isZero();
        assertThat(post("confirm", amina, null).getStatus()).isEqualTo(200);
        assertThat(post("confirm", amina, null).getStatus()).as("the same tap again").isEqualTo(200);
        assertThat(status()).isEqualTo("COMPLETED");
        assertThat(balance()).isEqualTo(new Ledger.Balance(2500, 0, 0, 0, 2250, 250, 0));
        assertThat(db.queryForObject("SELECT count(*) FROM payouts WHERE job_id = ?", Integer.class, job)).isEqualTo(1);
        assertThat(smsTo(MARY)).contains("2,250");
    }

    @Test
    void manyTapsAtOnceMakeOnePayout() throws Exception {
        started(2500, "FIXED");
        finishAfter(Duration.ofHours(3));
        try (var threads = Executors.newFixedThreadPool(8)) {
            Callable<Integer> tap = () -> post("confirm", amina, null).getStatus();
            for (var answer : threads.invokeAll(List.of(tap, tap, tap, tap, tap, tap, tap, tap))) assertThat(answer.get()).isEqualTo(200);
        }
        assertThat(payout()).isEqualTo(2250);
        assertThat(balance().held()).isZero();
    }

    @Test
    void confirmingAlsoEndsAHeldPayout() throws Exception {
        started(2500, "FIXED");
        finishAfter(Duration.ofHours(3));
        seen();
        twoDaysLater();
        heldBecause("NEW_PROVIDER");
        assertThat(post("confirm", amina, null).getStatus()).isEqualTo(200);
        assertThat(payout()).isEqualTo(2250);
        assertThat(cases("HELD_PAYOUT")).isZero();
    }

    // ---- 48 hours

    @Test
    void silenceFor48HoursPays() throws Exception {
        finished();
        assertThat(view(amina, "work.payday.confirmBy")).isEqualTo("2027-01-08T10:00:00Z");
        hoursAfterFinish(Duration.ofHours(48).minusSeconds(1));
        assertThat(status()).isEqualTo("AWAITING_CONFIRMATION");
        twoDaysLater();
        assertThat(status()).isEqualTo("COMPLETED");
        assertThat(payout()).isEqualTo(2250);
        workDeadlines.run();
        assertThat(payout()).isEqualTo(2250);
    }

    @Test
    void theClientIsRemindedAfter24And40Hours() throws Exception {
        finished();
        sms.reset();
        hoursAfterFinish(Duration.ofHours(24).minusSeconds(1));
        assertThat(smsTo(AMINA)).isEmpty();
        hoursAfterFinish(Duration.ofHours(24));
        workDeadlines.run();
        assertThat(sms.messages()).hasSize(1);
        hoursAfterFinish(Duration.ofHours(40));
        workDeadlines.run();
        assertThat(sms.messages()).hasSize(2);
        assertThat(smsTo(AMINA)).contains("Mary").contains("Open Zeidi");
    }

    @Test
    void moreWorkStartsTheTimeAgain() throws Exception {
        knownProvider();
        started(1600, "HOURLY");
        db.update("UPDATE jobs SET hours = 4, unit_price_kes = 400 WHERE id = ?", job);
        finishAfter(Duration.ofHours(3));
        post("more-work", amina, null);
        at(TEN.plus(Duration.ofHours(60)));
        workDeadlines.run();
        assertThat(status()).isEqualTo("IN_PROGRESS");
        assertThat(form("finish", mary, true, Map.of()).getStatus()).isEqualTo(200);
        seen();
        hoursAfterFinish(Duration.ofHours(47));
        assertThat(status()).isEqualTo("AWAITING_CONFIRMATION");
        twoDaysLater();
        assertThat(status()).isEqualTo("COMPLETED");
    }

    @Test
    void aHeldPayoutIsNeverPaidByTime() throws Exception {
        started(2500, "FIXED");
        finishAfter(Duration.ofHours(3));
        seen();
        twoDaysLater();
        assertThat(view(mary, "work.payday.underReview")).isEqualTo("true");
        assertThat(view(mary, "work.payday.decideBy")).isEqualTo("2027-01-09T10:00:00Z");
        assertThat(view(mary, "work.payday.newProvider")).isEqualTo("true");
        assertThat(view(amina, "work.payday.newProvider")).as("the provider's business").isEqualTo("false");
        assertThat(smsTo(MARY)).contains("review");
        for (int day = 3; day < 40; day += 6) hoursAfterFinish(Duration.ofDays(day));
        heldBecause("NEW_PROVIDER");
        assertThat(cases("HELD_PAYOUT")).isEqualTo(1);
    }

    // ---- each reason to stop

    private void arriveWithoutLocation() throws Exception {
        assertThat(post("arrive", mary, "{\"code\":\"" + code() + "\",\"withoutLocation\":true}").getStatus()).isEqualTo(200);
    }

    @ParameterizedTest
    @CsvSource(value = {"far, true", "none, true", "near, false"})
    void theLocationAtTheDoor(String where, boolean held) throws Exception {
        knownProvider();
        booked(2500, "FIXED");
        at(TEN);
        if (where.equals("none")) arriveWithoutLocation();
        else arrive(code(), where.equals("far") ? FIVE_KM_AWAY : AT_THE_DOOR);
        finishAfter(Duration.ofHours(3));
        seen();
        twoDaysLater();
        paidOrHeld(held, "LOCATION");
    }

    @ParameterizedTest
    @CsvSource({"1000, false", "1001, true"})
    void theDistanceAtTheDoor(int metres, boolean held) throws Exception {
        finished();
        int distance = db.queryForObject("SELECT ceil(ST_Distance(ST_SetSRID(ST_MakePoint(36.7620, -1.3958), 4326)::geography, "
                + "ST_Project(ST_SetSRID(ST_MakePoint(36.7620, -1.3958), 4326)::geography, ?, 0)))::int", Integer.class, metres);
        db.update("UPDATE location_checks SET distance_m = ?, result = CASE WHEN ? > limit_m THEN 'MISMATCH' ELSE 'OK' END WHERE job_id = ? AND moment = 'ARRIVE'",
                distance, distance, job);
        twoDaysLater();
        paidOrHeld(held, "LOCATION");
    }

    @Test
    void theLocationAtTheReturnVisit() throws Exception {
        knownProvider();
        quoteAfter(Duration.ofMinutes(30));
        UUID first = db.queryForObject("SELECT id FROM visits WHERE job_id = ?", UUID.class, job);
        finishAfter(Duration.ofHours(2));
        // A second visit with the phone somewhere else
        UUID second = db.queryForObject("INSERT INTO visits (job_id, provider_id, arrived_at, created_at) SELECT job_id, provider_id, arrived_at + interval '1 hour', "
                + "created_at + interval '1 hour' FROM visits WHERE id = ? RETURNING id", UUID.class, first);
        db.update("INSERT INTO location_checks (job_id, visit_id, moment, result, distance_m, limit_m, at) VALUES (?, ?, 'ARRIVE', 'MISMATCH', 5000, 1000, now())", job, second);
        seen();
        twoDaysLater();
        heldBecause("LOCATION");
    }

    @Test
    void anOpenCase() throws Exception {
        finished();
        db.update("INSERT INTO cases (job_id, provider_id, kind, status, opened_at, ready_at, decide_by) SELECT id, provider_id, 'ODD_REQUEST', 'OPEN', now(), now(), now() "
                + "FROM jobs WHERE id = ?", job);
        twoDaysLater();
        heldBecause("OPEN_CASE");
    }

    /** One bedroom takes 3 hours, and 33 percent of that is 59 minutes and 24 seconds. */
    @ParameterizedTest
    @CsvSource({"3564, false", "3563, true"})
    void unusuallyFastCleaning(int seconds, boolean held) throws Exception {
        knownProvider();
        started(2500, "FIXED");
        finishAfter(Duration.ofSeconds(seconds));
        seen();
        twoDaysLater();
        paidOrHeld(held, "FAST");
    }

    /** Four hours were booked. */
    @ParameterizedTest
    @CsvSource({"10800, false", "10799, true"})
    void moreThanAQuarterOfTheHoursUnused(int seconds, boolean held) throws Exception {
        knownProvider();
        started(1600, "HOURLY");
        db.update("UPDATE jobs SET hours = 4, unit_price_kes = 400 WHERE id = ?", job);
        finishAfter(Duration.ofSeconds(seconds));
        seen();
        twoDaysLater();
        paidOrHeld(held, "FAST");
    }

    @ParameterizedTest
    @CsvSource({"300, 1200, false", "299, 1200, true", "300, 1199, true"})
    void unusuallyFastRepairs(int toQuote, int labour, boolean held) throws Exception {
        knownProvider();
        quoteAfter(Duration.ofSeconds(toQuote));
        Instant paid = db.queryForObject("SELECT at FROM job_events WHERE job_id = ? AND to_status = 'IN_PROGRESS' ORDER BY id LIMIT 1", java.sql.Timestamp.class, job).toInstant();
        at(paid.plusSeconds(labour));
        form("finish", mary, true, Map.of());
        seen();
        twoDaysLater();
        paidOrHeld(held, "FAST");
        if (!held) assertThat(balance()).isEqualTo(new Ledger.Balance(3000, 0, 0, 0, 2700, 300, 0));
    }

    @ParameterizedTest
    @ValueSource(strings = {"never", "before the finish", "after the finish"})
    void theClientMustHaveSeenIt(String opened) throws Exception {
        knownProvider();
        started(2500, "FIXED");
        if (!opened.equals("never")) seen();
        finishAfter(Duration.ofHours(3));
        people.get("jobs", amina); // the list alone does not count
        view(mary, "status");      // nor does the provider
        if (opened.equals("after the finish")) seen();
        twoDaysLater();
        paidOrHeld(!opened.equals("after the finish"), "NOT_INFORMED");
    }

    @ParameterizedTest(name = "{0} confirmed jobs from {1} clients")
    @CsvSource({"3, 3, false", "2, 2, true", "3, 2, true", "5, 1, true"})
    void aNewProvider(int jobs, int clients, boolean held) throws Exception {
        confirmedJobs(jobs, clients, "CONFIRM", "CLIENT");
        started(2500, "FIXED");
        finishAfter(Duration.ofHours(3));
        seen();
        twoDaysLater();
        paidOrHeld(held, "NEW_PROVIDER");
    }

    @Test
    void automaticPayoutsDoNotMakeAProviderKnown() throws Exception {
        confirmedJobs(3, 3, "TIME_IS_UP", "SYSTEM");
        started(2500, "FIXED");
        finishAfter(Duration.ofHours(3));
        seen();
        twoDaysLater();
        heldBecause("NEW_PROVIDER");
    }

    @Test
    void anAdminStartedTheJob() throws Exception {
        knownProvider();
        booked(2500, "FIXED");
        at(TEN);
        assertThat(people.post("admin/jobs/" + job + "/arrive", admin, "{\"reason\":\"Her phone broke\"}").getStatus()).isEqualTo(204);
        finishAfter(Duration.ofHours(3));
        seen();
        twoDaysLater();
        heldBecause("ADMIN");
    }

    @Test
    void anAdminFinishedTheJob() throws Exception {
        knownProvider();
        started(2500, "FIXED");
        at(TEN.plus(Duration.ofHours(3)));
        people.post("admin/jobs/" + job + "/finish", admin, "{\"reason\":\"Her phone broke\"}");
        seen();
        twoDaysLater();
        heldBecause("ADMIN");
    }

    @Test
    void allReasonsAreKept() throws Exception {
        booked(2500, "FIXED");
        at(TEN);
        arriveWithoutLocation();
        finishAfter(Duration.ofMinutes(10));
        twoDaysLater();
        heldBecause("LOCATION,FAST,NOT_INFORMED,NEW_PROVIDER");
    }

    // ---- only the visit

    @Test
    void aDeclinedQuotePaysTheCallOutFeeAfter48Hours() throws Exception {
        knownProvider();
        started(500, "QUOTE");
        at(TEN.plus(Duration.ofMinutes(20)));
        quote(3000);
        answer("decline", amina, "{\"reason\":\"TOO_EXPENSIVE\",\"visitConfirmed\":false}");
        assertThat(status()).isEqualTo("AWAITING_CONFIRMATION");
        seen();
        twoDaysLater();
        assertThat(status()).isEqualTo("COMPLETED");
        assertThat(balance()).as("no commission on a call-out fee").isEqualTo(new Ledger.Balance(500, 0, 0, 0, 500, 0, 0));
    }

    @Test
    void theClientCanConfirmAVisitLater() throws Exception {
        started(500, "QUOTE");
        quote(3000);
        answer("decline", amina, "{\"reason\":\"TOO_EXPENSIVE\",\"visitConfirmed\":false}");
        assertThat(post("confirm", amina, null).getStatus()).isEqualTo(200);
        assertThat(payout()).isEqualTo(500);
    }

    // ---- work that is never finished

    @Test
    void workNeverMarkedFinishedGoesToAnAdminAfter24Hours() throws Exception {
        started(2500, "FIXED");
        at(TEN.plus(Duration.ofHours(24)).minusSeconds(1));
        workDeadlines.run();
        assertThat(cases("NOT_FINISHED")).isZero();
        at(TEN.plus(Duration.ofHours(24)));
        workDeadlines.run();
        workDeadlines.run();
        assertThat(cases("NOT_FINISHED")).isEqualTo(1);
        assertThat(status()).isEqualTo("IN_PROGRESS");
        assertThat(form("finish", mary, true, Map.of()).getStatus()).isEqualTo(200);
        assertThat(cases("NOT_FINISHED")).as("it is finished now").isZero();
    }
}
