package com.tasker.job;

import com.tasker.support.IntegrationTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static com.tasker.support.People.read;
import static org.assertj.core.api.Assertions.assertThat;

/** BOOK-01 to BOOK-04, PRICE-03 and the contact rule of BOOK-06: from a request to an accepted job. */
class BookingTest extends IntegrationTest {

    private int cleaning, help, plumbing, oneBedroom;
    private String amina, mary, dan;
    private String maryId, danId;

    @BeforeEach
    void maryAndDanClean() throws Exception {
        cleaning = service("House cleaning");
        help = service("Cleaning help");
        plumbing = service("Plumbing");
        oneBedroom = db.queryForObject("SELECT id FROM service_sizes WHERE service_id = ? AND name = '1 bedroom'", Integer.class, cleaning);
        amina = people.verified("Amina Yusuf", "0711000001", "CLIENT");
        mary = people.verified("Mary Wanjiku", "0711000002", "PROVIDER");
        dan = people.verified("Dan Otieno", "0711000003", "PROVIDER");
        db.update("UPDATE users SET approved_at = now(), location = ST_SetSRID(ST_MakePoint(36.775, -1.3958), 4326)::geography WHERE role = 'PROVIDER'");
        maryId = read(people.get("me", mary), "$.id");
        danId = read(people.get("me", dan), "$.id");
        prices(mary, 2500, 400);
        prices(dan, 2000, 300);
    }

    @AfterEach
    void putTheSettingsBack() {
        db.update("UPDATE settings SET value = starting_value");
        db.update("UPDATE services SET visible = name IN ('House cleaning', 'Cleaning help')");
    }

    // ---- BOOK-01

    @Test
    void theWholePathFromRequestToAccepted() throws Exception {
        String job = book();
        assertThat(read(ask(job, maryId, 2500), "$.invitation.providerName")).isEqualTo("Mary");
        assertThat(sms.messages().getLast().phoneNumber()).isEqualTo("+254711000002");
        assertThat(people.get("me/requests", mary).getContentAsString()).contains(job);

        assertThat(status(people.post("jobs/" + job + "/accept", mary, null))).isEqualTo("ACCEPTED");
        assertThat(sms.messages().getLast().phoneNumber()).isEqualTo("+254711000001");
        assertThat(sms.messages().getLast().text()).contains("Mary").contains("2,500");
        MockHttpServletResponse now = people.get("jobs/" + job, amina);
        assertThat(read(now, "$.provider.name")).isEqualTo("Mary Wanjiku");
        assertThat(read(now, "$.payBy")).isEqualTo("2027-01-04T06:30:00Z");
        assertThat(read(now, "$.steps")).contains("PAY", "CANCEL").doesNotContain("CHOOSE_PROVIDER");
        assertThat(db.queryForList("SELECT step FROM job_events WHERE job_id = ?::uuid ORDER BY id", String.class, job))
                .containsExactly("REQUEST", "CHOOSE_PROVIDER", "ACCEPT");
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = ';', quoteCharacter = '`', value = {
            "in the past; \"startsAt\":\"2027-01-06T07:00:00Z\"; \"startsAt\":\"2027-01-04T05:59:00Z\"",
            "a year away; \"startsAt\":\"2027-01-06T07:00:00Z\"; \"startsAt\":\"2028-01-04T05:59:00Z\"",
            "no time; \"startsAt\":\"2027-01-06T07:00:00Z\"; \"startsAt\":null",
            "no landmark; \"landmark\":\"Blue gate near the Total station\"; \"landmark\":\" \"",
            "no estate; \"estate\":\"Olekasasi\"; \"estate\":\"\"",
            "no size; \"sizeId\":; \"x\":",
            "hours on a fixed job; \"estate\"; \"hours\":3,\"estate\"",
            "no place at all; \"latitude\":-1.3958,\"longitude\":36.762; \"latitude\":null,\"longitude\":null",
            "half a place; \"longitude\":36.762; \"longitude\":null"})
    void anIncompleteRequestIsRefused(String why, String part, String instead) throws Exception {
        String body = cleaningBody().replace(part.trim(), instead.trim());
        assertThat(body).isNotEqualTo(cleaningBody());
        assertThat(request(amina, body, "key").getStatus()).isEqualTo(400);
        assertThat(jobs()).isZero();
    }

    @ParameterizedTest
    @CsvSource({"1, 400", "2, 201", "8, 201", "9, 400"})
    void hourlyWorkIsTwoToEightHours(int hours, int expected) throws Exception {
        assertThat(request(amina, helpBody(hours), "key").getStatus()).isEqualTo(expected);
    }

    @Test
    void withoutLocationTheClientPicksAnAreaAndNoPlaceIsInvented() throws Exception {
        int area = Integer.parseInt(read(people.get("areas", null), "$[0].id"));
        String body = cleaningBody().replace("\"latitude\":-1.3958,\"longitude\":36.762", "\"areaId\":" + area);
        String job = read(request(amina, body, "key"), "$.id");
        assertThat(db.queryForObject("SELECT location IS NULL FROM jobs WHERE id = ?::uuid", Boolean.class, job)).isTrue();
        assertThat(read(providers(job, ""), "$[0].distanceKm")).isNull();
        assertThat(request(amina, body.replace("\"areaId\":" + area, "\"areaId\":99999"), "other").getStatus()).isEqualTo(400);
    }

    @Test
    void aHiddenServiceCannotBeBooked() throws Exception {
        assertThat(request(amina, plumbingBody("Yes"), "key").getStatus()).isEqualTo(404);
    }

    @Test
    void theServicesOwnQuestionsMustBeAnswered() throws Exception {
        db.update("UPDATE services SET visible = true WHERE id = ?", plumbing);
        assertThat(request(amina, plumbingBody("Yes"), "a").getStatus()).isEqualTo(201);
        assertThat(request(amina, plumbingBody("Maybe"), "b").getStatus()).as("not one of the choices").isEqualTo(400);
        assertThat(request(amina, plumbingBody("Yes").replaceAll("\"answers\":\\[.*]", "\"answers\":[]"), "c").getStatus()).isEqualTo(400);
    }

    @Test
    void theSizeCanChangeWhileNobodyIsAsked() throws Exception {
        String job = book();
        int two = db.queryForObject("SELECT id FROM service_sizes WHERE service_id = ? AND name = '2 bedrooms'", Integer.class, cleaning);
        assertThat(read(people.call(HttpMethod.PATCH, "jobs/" + job, amina, "{\"sizeId\":" + two + "}"), "$.size")).isEqualTo("2 bedrooms");
        assertThat(people.call(HttpMethod.PATCH, "jobs/" + job, amina, "{\"sizeId\":99999}").getStatus()).isEqualTo(400);
        people.call(HttpMethod.PATCH, "jobs/" + job, amina, "{\"sizeId\":" + oneBedroom + "}");
        ask(job, maryId, 2500);
        assertThat(people.call(HttpMethod.PATCH, "jobs/" + job, amina, "{\"sizeId\":" + two + "}").getStatus())
                .as("Mary is looking at one bedroom").isEqualTo(409);
    }

    @Test
    void aDoubleTapMakesOneJob() throws Exception {
        List<MockHttpServletResponse> both = together(
                () -> request(amina, cleaningBody(), "same"), () -> request(amina, cleaningBody(), "same"));
        assertThat(both).extracting(MockHttpServletResponse::getStatus).containsOnly(201);
        assertThat(read(both.get(0), "$.id")).isEqualTo(read(both.get(1), "$.id"));
        assertThat(jobs()).isEqualTo(1);
        assertThat(request(amina, helpBody(3), "same").getStatus()).as("same key, other request").isEqualTo(422);
        assertThat(people.post("jobs", amina, cleaningBody()).getStatus()).as("no key").isEqualTo(400);
    }

    @Test
    void onlyAClientWithAVerifiedPhoneCanBook() throws Exception {
        assertThat(request(mary, cleaningBody(), "key").getStatus()).isEqualTo(403);
        String joy = read(people.register("Joy", "0711000005", "CLIENT"), "$.accessToken");
        assertThat(read(request(joy, cleaningBody(), "key"), "$.code")).isEqualTo("PHONE_NOT_VERIFIED");
    }

    // ---- BOOK-02

    @Test
    void theListShowsTheFullPriceAndNothingPrivate() throws Exception {
        MockHttpServletResponse list = providers(book(), "");
        assertThat(read(list, "$[*].name")).contains("Dan", "Mary");
        assertThat(read(list, "$[0].priceKes")).as("lowest price first").isEqualTo("2000");
        assertThat(read(list, "$[0].distanceKm")).as("rounded up to whole kilometres").isEqualTo("2");
        assertThat(list.getContentAsString()).doesNotContain("Otieno", "Wanjiku", "711", "latitude", "phone");

        MockHttpServletResponse hourly = providers(read(request(amina, helpBody(4), "h"), "$.id"), "");
        assertThat(read(hourly, "$[0].priceKes")).as("4 x 300").isEqualTo("1200");
    }

    @Test
    void theFilterUsesTheSameNumber() throws Exception {
        String job = read(request(amina, helpBody(4), "h"), "$.id"); // Dan 1200, Mary 1600
        assertThat(read(providers(job, "?maxPrice=1599"), "$[*].name")).isEqualTo("[\"Dan\"]");
        assertThat(read(providers(job, "?maxPrice=1600"), "$.length()")).isEqualTo("2");
        assertThat(providers(job, "?maxPrice=1199").getContentAsString()).isEqualTo("[]");
        db.update("UPDATE users SET rating = 4.9 WHERE id = ?::uuid", maryId);
        assertThat(read(providers(job, "?sort=RATING"), "$[0].name")).isEqualTo("Mary");
        assertThat(providers(job, "?sort=DROP").getStatus()).isEqualTo(400);
    }

    @ParameterizedTest
    @ValueSource(strings = {"is_available = false", "status = 'SUSPENDED'", "approved_at = NULL", "phone_verified_at = NULL"})
    void onlyProvidersWhoCanComeAreListedAndChosen(String change) throws Exception {
        String job = book();
        db.update("UPDATE users SET " + change + " WHERE id = ?::uuid", maryId);
        assertThat(providers(job, "").getContentAsString()).doesNotContain("Mary");
        assertThat(ask(job, maryId, 2500).getStatus()).as("by direct request").isEqualTo(409);
    }

    // ---- choosing, and PRICE-03

    @Test
    void ifThePriceChangedTheClientSeesTheNewOneFirst() throws Exception {
        String job = book();
        prices(mary, 2700, 400);
        MockHttpServletResponse refused = ask(job, maryId, 2500);
        assertThat(refused.getStatus()).isEqualTo(409);
        assertThat(read(refused, "$.code")).isEqualTo("PRICE_CHANGED");
        assertThat(read(refused, "$.message")).contains("2,700");
        assertThat(invitations()).isZero();
        assertThat(ask(job, maryId, 2700).getStatus()).isEqualTo(200);
    }

    @Test
    void theAgreedPriceNeverChangesAfterwards() throws Exception {
        String job = acceptedByMary();
        prices(mary, 4000, 400);
        db.update("UPDATE settings SET value = 20 WHERE key = 'commission_percent'");
        db.update("UPDATE settings SET value = 600 WHERE key = 'late_cancel_kes'");
        assertThat(db.queryForMap("SELECT price_kes, commission_percent, late_cancel_kes, late_cancel_percent FROM jobs WHERE id = ?::uuid", job))
                .containsEntry("price_kes", 2500).containsEntry("commission_percent", 10)
                .containsEntry("late_cancel_kes", 300).containsEntry("late_cancel_percent", 30);
        assertThat(read(people.get("jobs/" + job, amina), "$.priceKes")).isEqualTo("2500");
    }

    @Test
    void oneProviderIsAskedAtATime() throws Exception {
        String job = book();
        List<MockHttpServletResponse> both = together(() -> ask(job, maryId, 2500), () -> ask(job, danId, 2000));
        assertThat(both).extracting(MockHttpServletResponse::getStatus).containsExactlyInAnyOrder(200, 409);
        assertThat(invitations()).isEqualTo(1);
    }

    @Test
    void afterTheBookedTimeTheClientPicksANewTimeFirst() throws Exception {
        String job = book();
        clock.advance(Duration.ofDays(2).plusHours(1)); // booked for the 6th, 10:00
        amina = tokenOf(UUID.fromString(read(people.get("jobs/" + job, tokenOf(owner(job))), "$.client.id")));
        assertThat(read(ask(job, maryId, 2500), "$.code")).isEqualTo("NEW_TIME_NEEDED");
        assertThat(people.call(HttpMethod.PATCH, "jobs/" + job, amina, "{\"startsAt\":\"2027-01-08T07:00:00Z\"}").getStatus()).isEqualTo(200);
        assertThat(ask(job, maryId, 2500).getStatus()).isEqualTo(200);
        assertThat(people.call(HttpMethod.PATCH, "jobs/" + job, amina, "{\"startsAt\":\"2027-01-09T07:00:00Z\"}").getStatus())
                .as("not while Mary is deciding").isEqualTo(409);
    }

    // ---- BOOK-03

    @Test
    void onlyTheChosenProviderCanAnswer() throws Exception {
        String job = book();
        ask(job, maryId, 2500);
        assertThat(people.post("jobs/" + job + "/accept", dan, null).getStatus()).isEqualTo(404);
        assertThat(people.get("jobs/" + job, dan).getStatus()).isEqualTo(404);
        assertThat(people.post("jobs/" + job + "/accept", amina, null).getStatus()).isEqualTo(403);
        assertThat(people.post("jobs/" + job + "/decline", mary, null).getStatus()).isEqualTo(204);
        assertThat(sms.messages().getLast().text()).contains("Mary");
        assertThat(people.get("jobs/" + job, mary).getStatus()).as("no longer Mary's business").isEqualTo(404);
        assertThat(ask(job, danId, 2000).getStatus()).as("choose again, nothing retyped").isEqualTo(200);
        assertThat(providers(job, "").getStatus()).isEqualTo(200);
    }

    @ParameterizedTest(name = "after {0} minutes: {1}")
    @CsvSource({"59, 200", "60, 409"})
    void theAnswerMustComeInTime(int minutes, int expected) throws Exception {
        String job = book();
        ask(job, maryId, 2500);
        clock.advance(Duration.ofMinutes(minutes));
        assertThat(people.post("jobs/" + job + "/accept", tokenOf(UUID.fromString(maryId)), null).getStatus()).isEqualTo(expected);
    }

    @Test
    void acceptingAndWithdrawingAtTheSameMomentLeavesOneWinner() throws Exception {
        for (int round = 0; round < 5; round++) {
            String job = read(request(amina, cleaningBody(), "round " + round), "$.id");
            ask(job, maryId, 2500);
            List<MockHttpServletResponse> both = together(() -> people.post("jobs/" + job + "/accept", mary, null),
                    () -> people.call(HttpMethod.DELETE, "jobs/" + job + "/invitations/current", amina, null));
            String status = read(people.get("jobs/" + job, amina), "$.status");
            assertThat(both.stream().filter(answer -> answer.getStatus() < 300)).hasSize(1);
            assertThat(status).isEqualTo(both.get(0).getStatus() == 200 ? "ACCEPTED" : "REQUESTED");
        }
    }

    @Test
    void silenceAndLateMoneyAreCleanedUp() throws Exception {
        String job = book();
        ask(job, maryId, 2500);
        clock.advance(Duration.ofMinutes(60));
        deadlines.run();
        assertThat(sms.messages().getLast().text()).contains("Mary").contains("did not answer");
        assertThat(db.queryForList("SELECT status FROM job_invitations", String.class)).containsExactly("EXPIRED");

        mary = tokenOf(UUID.fromString(maryId));
        amina = tokenOf(owner(job));
        ask(job, maryId, 2500);
        people.post("jobs/" + job + "/accept", mary, null);
        clock.advance(Duration.ofMinutes(29));
        deadlines.run();
        assertThat(jobStatus(job)).isEqualTo("ACCEPTED");
        clock.advance(Duration.ofMinutes(1));
        deadlines.run();
        assertThat(jobStatus(job)).isEqualTo("REQUESTED");
        assertThat(db.queryForMap("SELECT provider_id, price_kes FROM jobs")).containsEntry("provider_id", null).containsEntry("price_kes", null);

        clock.advance(Duration.ofDays(7));
        deadlines.run();
        assertThat(jobStatus(job)).isEqualTo("CANCELLED");
    }

    @Test
    void anAcceptedProviderCanStepBackAndTheClientCanCancel() throws Exception {
        String job = acceptedByMary();
        assertThat(people.post("jobs/" + job + "/withdraw", dan, null).getStatus()).isEqualTo(404);
        assertThat(people.post("jobs/" + job + "/withdraw", mary, null).getStatus()).isEqualTo(204);
        assertThat(jobStatus(job)).isEqualTo("REQUESTED");
        assertThat(people.get("jobs/" + job, mary).getStatus()).isEqualTo(404);
        assertThat(people.post("jobs/" + job + "/cancel", amina, null).getStatus()).isEqualTo(200);
        assertThat(people.post("jobs/" + job + "/cancel", amina, null).getStatus()).as("a retry gets the same answer").isEqualTo(200);
        assertThat(ask(job, danId, 2000).getStatus()).isEqualTo(409);
    }

    @Test
    void nobodyPaysBeforeTheProviderAccepts() throws Exception {
        String job = book();
        assertThat(pay(job).getStatus()).isEqualTo(409);
        ask(job, maryId, 2500);
        assertThat(pay(job).getStatus()).isEqualTo(409);
        assertThat(mpesa.requests()).isEmpty();
    }

    // ---- BOOK-04

    @Test
    void theProviderAsksReadyMadeQuestionsOnly() throws Exception {
        String job = book();
        ask(job, maryId, 2500);
        MockHttpServletResponse request = people.get("jobs/" + job, mary);
        String question = read(request, "$.canAsk[1].id");
        clock.advance(Duration.ofMinutes(50));
        mary = tokenOf(UUID.fromString(maryId));
        amina = tokenOf(owner(job));

        assertThat(people.post("jobs/" + job + "/questions", mary, "{\"text\":\"Call me\"}").getStatus()).isEqualTo(400);
        assertThat(people.post("jobs/" + job + "/questions", mary, "{\"questionId\":999999}").getStatus()).isEqualTo(400);
        assertThat(people.post("jobs/" + job + "/questions", amina, "{\"questionId\":" + question + "}").getStatus()).isEqualTo(403);
        MockHttpServletResponse asked = people.post("jobs/" + job + "/questions", mary, "{\"questionId\":" + question + "}");
        assertThat(read(asked, "$.invitation.answerBy")).as("the hour starts again").isEqualTo("2027-01-04T07:50:00Z");
        assertThat(people.post("jobs/" + job + "/questions", mary, "{\"questionId\":" + question + "}").getStatus())
                .as("one open question at a time").isEqualTo(409);

        String id = read(asked, "$.questions[0].id");
        assertThat(answer(job, id, "Perhaps").getStatus()).as("not a choice").isEqualTo(400);
        assertThat(answer(job, id, "Yes").getStatus()).isEqualTo(200);
        assertThat(read(people.get("jobs/" + job, mary), "$.questions[0].answer")).isEqualTo("Yes");

        clock.advance(Duration.ofMinutes(10));
        String next = read(people.get("jobs/" + job, mary), "$.canAsk[1].id");
        assertThat(read(people.post("jobs/" + job + "/questions", mary, "{\"questionId\":" + next + "}"), "$.invitation.answerBy"))
                .as("only once").isEqualTo("2027-01-04T07:50:00Z");
    }

    @ParameterizedTest
    @ValueSource(strings = {"Call 0712345678", "0712 345 678", "0712-345-678", "0712.345.678", "+254 712 345 678", "254112345678",
            "o712 345 678", "07 12 34 56 78", "(0712) 345678", "piga 712345678", "٠٧١٢٣٤٥٦٧٨"})
    void phoneNumbersAreRefusedInEveryText(String text) throws Exception {
        assertThat(request(amina, cleaningBody().replace("Two windows are high", text), "a").getStatus()).isEqualTo(400);
        assertThat(request(amina, cleaningBody().replace("Blue gate near", text), "b").getStatus()).isEqualTo(400);
        assertThat(request(amina, cleaningBody().replace("Olekasasi", text), "c").getStatus()).isEqualTo(400);
        assertThat(jobs()).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"House 12, floor 3, 2 bathrooms", "Budget 2500 to 3000", "Plot 1234567", "Come 10:00 to 14:30 on 06/01/2027"})
    void ordinaryNumbersAreFine(String text) throws Exception {
        assertThat(request(amina, cleaningBody().replace("Two windows are high", text), "a").getStatus()).isEqualTo(201);
    }

    // ---- BOOK-06, before payment

    @Test
    void beforePaymentNobodySeesHowToReachTheOther() throws Exception {
        String job = book();
        ask(job, maryId, 2500);
        String asked = people.get("jobs/" + job, mary).getContentAsString();
        people.post("jobs/" + job + "/accept", mary, null);
        String accepted = people.get("jobs/" + job, mary).getContentAsString() + people.get("jobs", mary).getContentAsString();
        String client = people.get("jobs/" + job, amina).getContentAsString();

        assertThat(asked + accepted).contains("Ongata Rongai", "Two windows are high")
                .doesNotContain("Blue gate", "Olekasasi", "Yusuf", "711000001", "36.76", "-1.39");
        assertThat(client).contains("Blue gate").doesNotContain("711000002", "36.775");
    }

    // ---- helpers

    @org.springframework.beans.factory.annotation.Autowired private JobDeadlines deadlines;

    private String cleaningBody() {
        return com.tasker.support.People.cleaningRequest(cleaning, oneBedroom);
    }

    private String helpBody(int hours) {
        return cleaningBody().replace("\"serviceId\":" + cleaning + ",\"sizeId\":" + oneBedroom, "\"serviceId\":" + help + ",\"hours\":" + hours);
    }

    private String plumbingBody(String waterOff) {
        List<Integer> q = db.queryForList("SELECT id FROM service_questions WHERE service_id = ? ORDER BY id", Integer.class, plumbing);
        return cleaningBody().replace("\"serviceId\":" + cleaning + ",\"sizeId\":" + oneBedroom, """
                "serviceId":%d,"answers":[{"questionId":%d,"answer":"The kitchen tap"},{"questionId":%d,"answer":"%s"},{"questionId":%d,"answer":"1st floor"}]"""
                .formatted(plumbing, q.get(0), q.get(1), waterOff, q.get(2)));
    }

    private MockHttpServletResponse request(String token, String body, String key) throws Exception {
        return people.post("jobs", token, body, key);
    }

    private String book() throws Exception {
        MockHttpServletResponse made = request(amina, cleaningBody(), UUID.randomUUID().toString());
        assertThat(made.getStatus()).as(made.getContentAsString()).isEqualTo(201);
        return read(made, "$.id");
    }

    private String acceptedByMary() throws Exception {
        String job = book();
        ask(job, maryId, 2500);
        assertThat(people.post("jobs/" + job + "/accept", mary, null).getStatus()).isEqualTo(200);
        return job;
    }

    private MockHttpServletResponse ask(String job, String provider, int shownPrice) throws Exception {
        return people.post("jobs/" + job + "/invitations", amina, """
                {"providerId":"%s","shownPrice":%d}""".formatted(provider, shownPrice));
    }

    private MockHttpServletResponse answer(String job, String question, String text) throws Exception {
        return people.post("jobs/" + job + "/questions/" + question + "/answer", amina, "{\"answer\":\"" + text + "\"}");
    }

    private MockHttpServletResponse pay(String job) throws Exception {
        return people.post("jobs/" + job + "/payments", amina,
                "{\"chargeId\":\"%s\",\"phoneNumber\":\"254711000001\"}".formatted(UUID.randomUUID()), UUID.randomUUID().toString());
    }

    private MockHttpServletResponse providers(String job, String query) throws Exception {
        return people.get("jobs/" + job + "/providers" + query, amina);
    }

    private void prices(String token, int cleaningPrice, int hourPrice) throws Exception {
        assertThat(people.call(HttpMethod.PUT, "me/prices", token, """
                {"prices":[{"serviceId":%d,"sizeId":%d,"priceKes":%d},{"serviceId":%d,"priceKes":%d}]}"""
                .formatted(cleaning, oneBedroom, cleaningPrice, help, hourPrice)).getStatus()).isEqualTo(204);
    }

    private int service(String name) {
        return db.queryForObject("SELECT id FROM services WHERE name = ?", Integer.class, name);
    }

    private static String status(MockHttpServletResponse job) throws Exception { return read(job, "$.status"); }
    private String jobStatus(String job) { return db.queryForObject("SELECT status FROM jobs WHERE id = ?::uuid", String.class, job); }
    private UUID owner(String job) { return db.queryForObject("SELECT client_id FROM jobs WHERE id = ?::uuid", UUID.class, job); }
    private int jobs() { return db.queryForObject("SELECT count(*) FROM jobs", Integer.class); }
    private int invitations() { return db.queryForObject("SELECT count(*) FROM job_invitations", Integer.class); }

    @SafeVarargs
    private static List<MockHttpServletResponse> together(Callable<MockHttpServletResponse>... calls) throws Exception {
        try (ExecutorService both = Executors.newFixedThreadPool(calls.length)) {
            List<MockHttpServletResponse> answers = new java.util.ArrayList<>();
            for (var answer : both.invokeAll(List.of(calls))) answers.add(answer.get());
            return answers;
        }
    }
}
