package com.tasker.visit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.stream.Stream;

import static com.tasker.support.People.read;
import static org.assertj.core.api.Assertions.assertThat;

/** VISIT-01 and VISIT-02: the code at the door proves the visit, and a place that does not fit is written down. */
class ArrivalTest extends VisitTestBase {

    private String check(String moment) {
        return db.queryForObject("SELECT result FROM location_checks WHERE job_id = ? AND moment = ? ORDER BY id DESC LIMIT 1", String.class, job, moment);
    }

    // ---- on my way

    @Test
    void settingOffOpensNinetyMinutesBefore() throws Exception {
        minutesAfterTen(-91);
        MockHttpServletResponse early = setOff(AT_THE_DOOR);
        assertThat(early.getStatus()).isEqualTo(409);
        assertThat(error(early)).isEqualTo("TOO_EARLY");
        minutesAfterTen(-90);
        assertThat(setOff(AT_THE_DOOR).getStatus()).isEqualTo(200);
        assertThat(status()).isEqualTo("ON_THE_WAY");
        assertThat(smsTo(AMINA)).contains("Mary is on the way");
        assertThat(setOff(AT_THE_DOOR).getStatus()).as("the same tap again").isEqualTo(200);
        assertThat(db.queryForObject("SELECT count(*) FROM location_checks", Integer.class)).isEqualTo(1);
        assertThat(sms.messages()).hasSize(1);
    }

    @ParameterizedTest
    @CsvSource(delimiter = ';', value = {AT_THE_DOOR + "; OK", FIVE_KM_AWAY + "; OK", THIRTY_KM_AWAY + "; MISMATCH", "null; MISSING"})
    void whereMarySetsOffIsWrittenDownButNeverBlocks(String location, String expected) throws Exception {
        minutesAfterTen(-60);
        assertThat(setOff(location).getStatus()).isEqualTo(200);
        assertThat(check("SET_OFF")).isEqualTo(expected);
    }

    // ---- the code

    @Test
    void onlyTheClientEverSeesTheCode() throws Exception {
        String code = code();
        assertThat(code).matches("\\d{4}");
        assertThat(code()).as("it can be opened again").isEqualTo(code);
        assertThat(people.get("jobs/" + job + "/code", mary).getStatus()).isEqualTo(403);
        assertThat(people.get("jobs/" + job + "/code", admin).getStatus()).isEqualTo(403);
        assertThat(people.get("jobs/" + job + "/code", people.verified("Eve", "0711000007", "CLIENT")).getStatus()).isEqualTo(404);
        for (String token : new String[]{mary, admin, amina}) {
            for (String path : new String[]{"jobs/" + job, "jobs", "jobs/" + job + "/contact"}) {
                assertThat(people.get(path, token).getContentAsString()).doesNotContain("\"" + code + "\"");
            }
        }
        assertThat(db.queryForList("SELECT * FROM visits").toString()).as("not even in the database").doesNotContain("=" + code + ",", "=" + code + "}");
    }

    @Test
    void theCodeComesBySmsToTheClientOnly() throws Exception {
        booked(2500, "FIXED");
        assertThat(smsTo(AMINA)).contains(code());
        assertThat(smsTo(MARY)).doesNotContain(code());
    }

    @Test
    void thereIsNoCodeBeforePayment() throws Exception {
        job = testJob("ACCEPTED", aminaId, maryId);
        assertThat(people.get("jobs/" + job + "/code", amina).getStatus()).isEqualTo(409);
        assertThat(setOff(AT_THE_DOOR).getStatus()).isEqualTo(409);
        assertThat(arrive("0000", AT_THE_DOOR).getStatus()).isEqualTo(409);
    }

    @Test
    void codesAreNotTheSameForEveryJob() throws Exception {
        Set<String> codes = new HashSet<>();
        for (int i = 0; i < 6; i++) {
            booked(2500, "FIXED");
            codes.add(code());
        }
        assertThat(codes.size()).isGreaterThan(3);
    }

    // ---- at the door

    @ParameterizedTest
    @CsvSource({"FIXED, IN_PROGRESS", "HOURLY, IN_PROGRESS", "QUOTE, INSPECTING"})
    void theRightCodeStartsTheJob(String type, String expected) throws Exception {
        booked(500, type);
        sms.reset();
        minutesAfterTen(0);
        String code = code();
        assertThat(arrive(code, AT_THE_DOOR).getStatus()).isEqualTo(200);
        assertThat(status()).isEqualTo(expected);
        assertThat(check("ARRIVE")).isEqualTo("OK");
        assertThat(smsTo(AMINA)).contains("Mary has arrived. If Mary is not with you").contains("Report a problem");
        assertThat(arrive(code, AT_THE_DOOR).getStatus()).as("a retry after a lost answer").isEqualTo(200);
        assertThat(sms.messages()).hasSize(1);
        assertThat(people.get("jobs/" + job + "/code", amina).getStatus()).as("used").isEqualTo(409);
        assertThat(read(people.get("jobs/" + job, amina), "$.visit.arrivedAt")).isEqualTo(TEN.toString());
    }

    @Test
    void afterFiveWrongTriesEvenTheRightCodeIsRefusedUntilAnAdminMakesANewOne() throws Exception {
        minutesAfterTen(0);
        String right = code(), wrong = wrongCode();
        for (int left = 4; left >= 1; left--) {
            MockHttpServletResponse answer = arrive(wrong, AT_THE_DOOR);
            assertThat(answer.getStatus()).isEqualTo(400);
            assertThat(read(answer, "$.message")).contains(left + (left == 1 ? " try left" : " tries left"));
        }
        assertThat(arrive(wrong, AT_THE_DOOR).getStatus()).isEqualTo(423);
        assertThat(arrive(right, AT_THE_DOOR).getStatus()).isEqualTo(423);
        assertThat(status()).isEqualTo("BOOKED");

        assertThat(people.post("admin/jobs/" + job + "/code/unlock", mary, "{\"reason\":\"me\"}").getStatus()).isEqualTo(403);
        assertThat(people.post("admin/jobs/" + job + "/code/unlock", admin, "{\"reason\":\"\"}").getStatus()).isEqualTo(400);
        sms.reset();
        MockHttpServletResponse unlocked = people.post("admin/jobs/" + job + "/code/unlock", admin, "{\"reason\":\"Spoke to both\"}");
        assertThat(unlocked.getStatus()).isEqualTo(204);
        assertThat(smsTo(AMINA)).contains(code());
        assertThat(smsTo(MARY)).doesNotContain(code());
        assertThat(arrive(code(), AT_THE_DOOR).getStatus()).isEqualTo(200);
        assertThat(db.queryForObject("SELECT count(*) FROM admin_actions WHERE target_id = ?", Integer.class, job)).isEqualTo(1);
    }

    @Test
    void guessingAtTheSameMomentDoesNotGiveMoreTries() throws Exception {
        minutesAfterTen(0);
        String wrong = wrongCode();
        try (var threads = Executors.newFixedThreadPool(12)) {
            Callable<Integer> guess = () -> arrive(wrong, AT_THE_DOOR).getStatus();
            var answers = threads.invokeAll(Stream.generate(() -> guess).limit(12).toList());
            int tries = 0;
            for (var answer : answers) if (answer.get() == 400) tries++;
            assertThat(tries).isEqualTo(4);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "123", "12345", "abcd", " 12 3"})
    void aCodeThatCannotBeRightIsNotCounted(String code) throws Exception {
        minutesAfterTen(0);
        assertThat(arrive(code, AT_THE_DOOR).getStatus()).isEqualTo(400);
        assertThat(db.queryForObject("SELECT wrong_tries FROM visits WHERE job_id = ?", Integer.class, job)).isZero();
    }

    // ---- the place

    @Test
    void aWrongPlaceNeverBlocksButIsWrittenDown() throws Exception {
        minutesAfterTen(0);
        MockHttpServletResponse answer = arrive(code(), FIVE_KM_AWAY);
        assertThat(answer.getStatus()).isEqualTo(200);
        assertThat(check("ARRIVE")).isEqualTo("MISMATCH");
        assertThat(db.queryForObject("SELECT distance_m FROM location_checks WHERE moment = 'ARRIVE'", Integer.class)).isBetween(4900, 5100);
    }

    @Test
    void aPhoneCannotClaimToBeVagueToHideAWrongPlace() throws Exception {
        minutesAfterTen(0);
        arrive(code(), "{\"latitude\":-1.4408,\"longitude\":36.7620,\"accuracyM\":100000}");
        assertThat(check("ARRIVE")).isEqualTo("MISMATCH");
    }

    @Test
    void aMissingLocationIsAskedForOnceThenAccepted() throws Exception {
        minutesAfterTen(0);
        MockHttpServletResponse first = arrive(code(), "null");
        assertThat(first.getStatus()).isEqualTo(409);
        assertThat(error(first)).isEqualTo("LOCATION_MISSING");
        assertThat(status()).isEqualTo("BOOKED");
        assertThat(post("arrive", mary, "{\"code\":\"" + code() + "\",\"withoutLocation\":true}").getStatus()).isEqualTo(200);
        assertThat(check("ARRIVE")).isEqualTo("MISSING");
    }

    @Test
    void withoutLocationMaryCanAddOnePhotoOfTheWorkArea() throws Exception {
        minutesAfterTen(0);
        assertThat(workArea(mary)).as("before arriving").isEqualTo(409);
        post("arrive", mary, "{\"code\":\"" + code() + "\",\"withoutLocation\":true}");
        assertThat(read(people.get("jobs/" + job, mary), "$.visit.needsPhoto")).isEqualTo("true");
        assertThat(workArea(amina)).isEqualTo(403);
        assertThat(workArea(mary)).isEqualTo(201);
        assertThat(workArea(mary)).as("one is enough").isEqualTo(409);
        assertThat(read(people.get("jobs/" + job, mary), "$.visit.needsPhoto")).isEqualTo("false");
    }

    private int workArea(String token) throws Exception {
        var out = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(20, 20, java.awt.image.BufferedImage.TYPE_INT_RGB), "jpg", out);
        return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart("/api/v1/jobs/" + job + "/work-area-photos")
                .file(new org.springframework.mock.web.MockMultipartFile("file", "a.jpg", "image/jpeg", out.toByteArray()))
                .header("Authorization", "Bearer " + token)).andReturn().getResponse().getStatus();
    }

    @Test
    void aMissingLocationDoesNotTellAGuesserThatTheCodeIsRightForFree() throws Exception {
        minutesAfterTen(0);
        assertThat(arrive(wrongCode(), "null").getStatus()).isEqualTo(400);
        assertThat(db.queryForObject("SELECT wrong_tries FROM visits WHERE job_id = ?", Integer.class, job)).isEqualTo(1);
    }

    @Test
    void withoutAnExactPlaceTheAreaCounts() throws Exception {
        db.update("UPDATE jobs SET location = NULL WHERE id = ?", job);
        minutesAfterTen(0);
        arrive(code(), FIVE_KM_AWAY); // 5 km from the middle of an area that is 5 km wide each way
        assertThat(check("ARRIVE")).isEqualTo("OK");
    }

    // ---- others

    @Test
    void anAdminCanStartAJobWithAReason() throws Exception {
        minutesAfterTen(5);
        assertThat(people.post("admin/jobs/" + job + "/arrive", admin, "{\"reason\":\" \"}").getStatus()).isEqualTo(400);
        assertThat(people.post("admin/jobs/" + job + "/arrive", admin, "{\"reason\":\"Client called, phone is broken\"}").getStatus()).isEqualTo(204);
        assertThat(status()).isEqualTo("IN_PROGRESS");
        assertThat(db.queryForObject("SELECT started_by_admin FROM visits WHERE job_id = ?", Boolean.class, job)).isTrue();
    }

    @Test
    void nobodyElseCanDoTheProvidersSteps() throws Exception {
        minutesAfterTen(0);
        String eve = people.verified("Eve", "0711000007", "PROVIDER"), code = code();
        for (String step : new String[]{"set-off", "arrive"}) {
            String body = "{\"code\":\"" + code + "\",\"location\":" + AT_THE_DOOR + "}";
            assertThat(post(step, amina, body).getStatus()).isEqualTo(403);
            assertThat(post(step, admin, body).getStatus()).isEqualTo(403);
            assertThat(post(step, eve, body).getStatus()).isEqualTo(404);
        }
        assertThat(status()).isEqualTo("BOOKED");
    }
}
