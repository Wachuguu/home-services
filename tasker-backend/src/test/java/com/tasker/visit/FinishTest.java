package com.tasker.visit;

import com.tasker.work.Finishing;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** HOUR-02, and marking work as finished. */
class FinishTest extends WorkTestBase {

    private MockHttpServletResponse finish(boolean photo) throws Exception {
        return form("finish", mary, photo, Map.of());
    }

    /** Four hours from 10:00, and Mary finishes after this many minutes. */
    private void finishedAfter(int minutes) throws Exception {
        started(1600, "HOURLY");
        db.update("UPDATE jobs SET hours = 4, unit_price_kes = 400 WHERE id = ?", job);
        minutesAfterTen(minutes);
        assertThat(finish(true).getStatus()).isEqualTo(200);
        assertThat(status()).isEqualTo("AWAITING_CONFIRMATION");
    }

    /** Photos are always optional (A-32). */
    @Test
    void finishingWorksWithoutAPhoto() throws Exception {
        started(2500, "FIXED");
        assertThat(finish(false).getStatus()).isEqualTo(200);
        assertThat(status()).isEqualTo("AWAITING_CONFIRMATION");
        assertThat(view(amina, "work.finish.photoId")).isNull();
        assertThat(post("confirm", amina, null).getStatus()).isEqualTo(200);
        assertThat(payout()).isEqualTo(2250);
    }

    @Test
    void onlyTheProvider() throws Exception {
        started(2500, "FIXED");
        
        assertThat(form("finish", amina, true, Map.of()).getStatus()).isEqualTo(403);
        assertThat(finish(true).getStatus()).isEqualTo(200);
        assertThat(finish(true).getStatus()).as("the same tap again").isEqualTo(200);
        assertThat(db.queryForObject("SELECT count(*) FROM job_photos WHERE job_id = ? AND kind = 'FINISH'", Integer.class, job)).isEqualTo(1);
        assertThat(smsTo(AMINA)).contains("finished");
        assertThat(balance().held()).isEqualTo(2500);
    }

    @Test
    void theClientSeesTheTimeLeft() throws Exception {
        finishedAfter(180);
        assertThat(view(amina, "work.finish.minutesLeft")).isEqualTo("60");
        assertThat(view(amina, "work.finish.early")).isEqualTo("true");
        assertThat(people.get("jobs/" + job + "/photos/" + view(amina, "work.finish.photoId"), amina).getStatus()).isEqualTo(200);
        assertThat(steps(amina)).contains("MORE_WORK");
        assertThat(smsTo(AMINA)).contains("1 hour early");
    }

    @Test
    void thirtyMinutesLeftIsNotEarly() throws Exception {
        finishedAfter(210);
        assertThat(view(amina, "work.finish.early")).isEqualTo("false");
    }

    @Test
    void moreWorkKeepsTheJobOpenUntilTheBookedEnd() throws Exception {
        finishedAfter(180);
        assertThat(post("more-work", mary, null).getStatus()).isEqualTo(403);
        assertThat(post("more-work", amina, null).getStatus()).isEqualTo(200);
        assertThat(status()).isEqualTo("IN_PROGRESS");
        assertThat(view(amina, "work.paidUntil")).isEqualTo("2027-01-06T11:00:00Z");
        assertThat(smsTo(MARY)).contains("more work");
        clock.advance(Duration.ofMinutes(5));
        assertThat(finish(true).getStatus()).isEqualTo(200);
    }

    @Test
    void moreWorkIsRefusedMoreThan10MinutesAfterFinished() throws Exception {
        finishedAfter(180);
        clock.advance(Duration.ofMinutes(10));
        assertThat(steps(amina)).contains("MORE_WORK");
        clock.advance(Duration.ofSeconds(1));
        assertThat(steps(amina)).doesNotContain("MORE_WORK");
        assertThat(post("more-work", amina, null).getStatus()).isEqualTo(409);
    }

    @Test
    void moreWorkIsRefusedAfterTheBookedEnd() throws Exception {
        finishedAfter(235);
        minutesAfterTen(240);
        assertThat(post("more-work", amina, null).getStatus()).isEqualTo(409);
    }

    @Test
    void moreWorkIsOnlyForHourlyJobs() throws Exception {
        started(2500, "FIXED");
        finish(true);
        assertThat(post("more-work", amina, null).getStatus()).isEqualTo(409);
    }

    @Test
    void anUnreasonableRequestGoesToAnAdmin() throws Exception {
        started(1600, "HOURLY");
        assertThat(post("report-request", mary, "{\"text\":\"Wash the car\"}").getStatus()).as("nothing was asked").isEqualTo(409);
        minutesAfterTen(30);
        finish(true);
        post("more-work", amina, null);
        assertThat(post("report-request", mary, "{\"text\":\"Wash the car\"}").getStatus()).isEqualTo(200);
        assertThat(cases("ODD_REQUEST")).isEqualTo(1);
        assertThat(com.tasker.support.People.read(people.get("admin/cases", admin), "$[0].note")).isEqualTo("Wash the car");
        assertThat(decide("ODD_REQUEST", "NOTED").getStatus()).isEqualTo(200);
    }

    @ParameterizedTest(name = "{1} of {0} minutes unused: held {2}")
    @CsvSource({"240, 60, false", "240, 61, true", "120, 30, false", "120, 31, true", "240, 0, false"})
    void moreThanAQuarterUnusedStopsTheAutomaticPayout(int booked, int unused, boolean held) {
        assertThat(Finishing.mostlyUnused(booked, unused, 25)).isEqualTo(held);
    }

    @Test
    void finishingClosesAnUnpaidChange() throws Exception {
        started(1600, "HOURLY");
        db.update("UPDATE jobs SET hours = 4, unit_price_kes = 400 WHERE id = ?", job);
        change(mary, false, "type", "HOURS", "hours", "1");
        answer("approve", amina, null);
        askPhone();
        assertThat(error(finish(true))).as("wait for M-Pesa for a moment").isEqualTo("PAYMENT_CHECKING");
        clock.advance(Duration.ofMinutes(3));
        assertThat(finish(true).getStatus()).isEqualTo(200);
        assertThat(change("status")).isEqualTo("EXPIRED");
        confirm();
        assertThat(balance().held()).as("the late money goes back").isEqualTo(1600);
        assertThat(balance().refundsWaiting()).isEqualTo(400);
    }

    @Test
    void anAdminCanFinishWithAReason() throws Exception {
        started(2500, "FIXED");
        assertThat(people.post("admin/jobs/" + job + "/finish", admin, "{}").getStatus()).isEqualTo(400);
        assertThat(people.post("admin/jobs/" + job + "/finish", admin, "{\"reason\":\"Her phone broke\"}").getStatus()).isEqualTo(204);
        assertThat(status()).isEqualTo("AWAITING_CONFIRMATION");
        assertThat(people.post("admin/jobs/" + job + "/finish", mary, "{\"reason\":\"x\"}").getStatus()).isEqualTo(403);
    }
}
