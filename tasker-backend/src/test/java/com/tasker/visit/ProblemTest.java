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

/** DISP-01, DONE-03, ADM-01, ADM-05 and ADM-06: problems, held payouts and what admins decide. */
class ProblemTest extends WorkTestBase {

    private static final String REPORT = "{\"kind\":\"NOT_FINISHED\",\"reason\":\"The kitchen was not cleaned\"}";

    @Autowired Payouts payouts;
    @Autowired Refunds refunds;

    private void finish() throws Exception {
        at(TEN.plus(Duration.ofHours(3)));
        assertThat(form("finish", mary, true, Map.of()).getStatus()).isEqualTo(200);
        seen();
        sms.reset();
    }

    private void finished() throws Exception {
        started(2500, "FIXED");
        finish();
    }

    private void later(Duration time) {
        at(clock.instant().plus(time));
        workDeadlines.run();
        deadlines.run();
    }

    private void disputed() throws Exception {
        finished();
        assertThat(post("problem", amina, REPORT).getStatus()).isEqualTo(200);
        assertThat(status()).isEqualTo("DISPUTED");
    }

    private void held() throws Exception {
        finished();
        later(Duration.ofHours(48));
        assertThat(cases("HELD_PAYOUT")).isEqualTo(1);
        sms.reset();
    }

    private UUID caseId() {
        return db.queryForObject("SELECT id FROM cases WHERE job_id = ? ORDER BY opened_at DESC, status DESC LIMIT 1", UUID.class, job);
    }

    private MockHttpServletResponse settle(int refund) throws Exception {
        return cases("decide", "{\"outcome\":\"SETTLE\",\"refundKes\":" + refund + ",\"reason\":\"One room was not done\"}");
    }

    private MockHttpServletResponse cases(String action, String body) throws Exception {
        return people.post("admin/cases/" + caseId() + "/" + action, admin, body);
    }

    private MockHttpServletResponse called(boolean reached) throws Exception {
        return cases("contact-attempts", "{\"reached\":" + reached + ",\"note\":\"Phone\"}");
    }

    private MockHttpServletResponse admins(String step) throws Exception {
        return people.post("admin/jobs/" + job + "/" + step, admin, "{\"reason\":\"Safety\"}");
    }

    private MockHttpServletResponse tell(String token, String text, boolean photo) throws Exception {
        return form("evidence", token, photo, text == null ? Map.of() : Map.of("text", text));
    }

    // ---- reporting

    @Test
    void aReportNeedsAReasonAndStopsThePayoutAtOnce() throws Exception {
        finished();
        assertThat(post("problem", amina, "{}").getStatus()).isEqualTo(400);
        assertThat(post("problem", mary, REPORT).getStatus()).isEqualTo(403);
        assertThat(post("problem", admin, REPORT).getStatus()).as("admins do it elsewhere").isEqualTo(403);
        assertThat(post("problem", people.verified("Eve Njeri", "0711000066", "CLIENT"), REPORT).getStatus()).isEqualTo(404);
        assertThat(post("problem", amina, REPORT).getStatus()).isEqualTo(200);
        assertThat(post("problem", amina, REPORT).getStatus()).as("the same tap again").isEqualTo(200);
        assertThat(cases("DISPUTE")).isEqualTo(1);
        assertThat(smsTo(MARY)).contains("problem").contains("24 hours");
        assertThat(view(mary, "problem.reason")).isEqualTo("The kitchen was not cleaned");
        assertThat(view(mary, "problem.kind")).isEqualTo("NOT_FINISHED");
        assertThat(view(mary, "problem.evidenceUntil")).isEqualTo("2027-01-07T10:00:00Z");
        assertThat(view(amina, "problem.decideBy")).isEqualTo("2027-01-09T10:00:00Z");
        assertThat(post("confirm", amina, null).getStatus()).isEqualTo(409);
        for (int i = 0; i < 20; i++) later(Duration.ofDays(2));
        assertThat(status()).isEqualTo("DISPUTED");
        assertThat(payout()).isZero();
    }

    @Test
    void oneSecondBeforeTheDeadlineIsInTime() throws Exception {
        knownProvider();
        finished();
        later(Duration.ofHours(48).minusSeconds(1));
        assertThat(post("problem", amina, REPORT).getStatus()).isEqualTo(200);
        later(Duration.ofSeconds(1));
        assertThat(payout()).isZero();
    }

    @Test
    void afterThePayoutItIsTooLate() throws Exception {
        knownProvider();
        finished();
        later(Duration.ofHours(48));
        assertThat(status()).isEqualTo("COMPLETED");
        assertThat(post("problem", amina, REPORT).getStatus()).isEqualTo(409);
    }

    @Test
    void confirmingAndReportingAtOnceHasOneWinner() throws Exception {
        finished();
        try (var threads = Executors.newFixedThreadPool(2)) {
            Callable<Integer> yes = () -> post("confirm", amina, null).getStatus(), no = () -> post("problem", amina, REPORT).getStatus();
            List<Integer> answers = new java.util.ArrayList<>();
            for (var answer : threads.invokeAll(List.of(yes, no))) answers.add(answer.get());
            assertThat(answers).containsExactlyInAnyOrder(200, 409);
        }
        assertThat(payout()).isEqualTo(status().equals("COMPLETED") ? 2250 : 0);
    }

    @Test
    void duringTheWorkUnpaidChangesCloseAndLateMoneyGoesBack() throws Exception {
        started(1600, "HOURLY");
        change(mary, false, "type", "HOURS", "hours", "1");
        answer("approve", amina, null);
        int extra = db.queryForObject("SELECT amount_kes FROM charges WHERE job_id = ? AND status = 'OPEN'", Integer.class, job);
        askPhone();
        assertThat(post("problem", amina, REPORT).getStatus()).as("also while a payment is on its way").isEqualTo(200);
        assertThat(change("status")).isEqualTo("EXPIRED");
        confirm();
        assertThat(balance()).isEqualTo(new Ledger.Balance(1600 + extra, extra, 0, 1600));
    }

    @ParameterizedTest
    @CsvSource({"BOOKED, 409", "INSPECTING, 200", "RETURN_DUE, 200"})
    void whenAProblemCanBeReported(String when, int expected) throws Exception {
        if (when.equals("INSPECTING")) started(500, "QUOTE");
        if (when.equals("RETURN_DUE")) {
            labourPaid();
            String time = "{\"time\":\"" + clock.instant().plus(Duration.ofDays(1)) + "\"}";
            post("return-visit", mary, time);
            assertThat(post("return-visit/accept", amina, time).getStatus()).isEqualTo(200);
        }
        assertThat(status()).isEqualTo(when);
        assertThat(post("problem", amina, REPORT).getStatus()).isEqualTo(expected);
    }

    @Test
    void anAdminCanReportWithAReason() throws Exception {
        finished();
        assertThat(people.post("admin/jobs/" + job + "/problem", mary, REPORT).getStatus()).isEqualTo(403);
        assertThat(people.post("admin/jobs/" + job + "/problem", admin, "{}").getStatus()).isEqualTo(400);
        assertThat(admins("problem").getStatus()).isEqualTo(204);
        assertThat(status()).isEqualTo("DISPUTED");
        assertThat(smsTo(AMINA)).contains("24 hours");
    }

    @ParameterizedTest
    @CsvSource({"NOT_FINISHED, 200", "BROKEN, 200", "CASH, 200", "OTHER, 400", "NONSENSE, 400"})
    void aQuickChoiceNeedsNoTypingExceptOther(String kind, int expected) throws Exception {
        finished();
        assertThat(post("problem", amina, "{\"kind\":\"" + kind + "\"}").getStatus()).isEqualTo(expected);
        assertThat(status()).isEqualTo(expected == 200 ? "DISPUTED" : "AWAITING_CONFIRMATION");
    }

    @Test
    void theClientKnowsBeforehandThatOurTeamChecksThePayout() throws Exception {
        finished();
        assertThat(view(amina, "work.payday.willBeChecked")).as("Mary is new").isEqualTo("true");
        assertThat(view(mary, "work.payday.willBeChecked")).as("never says why or that").isEqualTo("false");
        confirmedJobs(3, 3, "CONFIRM", "CLIENT");
        assertThat(view(amina, "work.payday.willBeChecked")).isEqualTo("false");
    }

    // ---- evidence

    @Test
    void bothSidesHave24Hours() throws Exception {
        disputed();
        assertThat(tell(mary, null, true).getStatus()).isEqualTo(200);
        String marys = view(mary, "problem.mine[0].photoId");
        assertThat(people.get("jobs/" + job + "/photos/" + marys, amina).getStatus()).as("the provider's photos are only for our team").isEqualTo(404);
        db.update("DELETE FROM case_evidence");
        assertThat(tell(mary, null, false).getStatus()).as("nothing in it").isEqualTo(400);
        assertThat(tell(mary, "There was no water after 12:00", false).getStatus()).isEqualTo(200);
        assertThat(tell(amina, null, true).getStatus()).isEqualTo(200);
        assertThat(tell(admin, "x", false).getStatus()).isEqualTo(403);
        assertThat(tell(people.verified("Eve Njeri", "0711000066", "CLIENT"), "x", false).getStatus()).isEqualTo(404);
        assertThat(view(mary, "problem.mine.length()")).as("each side sees its own").isEqualTo("1");
        assertThat(view(amina, "problem.mine.length()")).isEqualTo("1");
        String photo = view(amina, "problem.mine[0].photoId");
        assertThat(people.get("jobs/" + job + "/photos/" + photo, amina).getStatus()).isEqualTo(200);
        assertThat(people.get("jobs/" + job + "/photos/" + photo, admin).getStatus()).isEqualTo(200);
        assertThat(people.get("jobs/" + job + "/photos/" + photo, mary).getStatus()).as("the provider must be able to answer").isEqualTo(200);
        assertThat(view(mary, "problem.theirs[0].photoId")).isEqualTo(photo);
        at(clock.instant().plusSeconds(60));
        tell(amina, "The kitchen floor is wet", false);
        assertThat(view(mary, "problem.theirs[1].text")).as("words too").isEqualTo("The kitchen floor is wet");
        assertThat(view(amina, "problem.theirs.length()")).isEqualTo("0");
        assertThat(read(people.get("admin/cases/" + caseId(), admin), "$.evidence.length()")).isEqualTo("3");
        assertThat(error(settle(0))).as("they can still write").isEqualTo("WAITING_FOR_ANSWER");
        at(TEN.plus(Duration.ofHours(27)).minusSeconds(1));
        assertThat(tell(mary, "One more thing", false).getStatus()).isEqualTo(200);
        at(TEN.plus(Duration.ofHours(27)));
        assertThat(tell(mary, "Too late", false).getStatus()).isEqualTo(409);
        assertThat(settle(0).getStatus()).isEqualTo(200);
    }

    @Test
    void fivePhotosEachAtMost() throws Exception {
        disputed();
        for (int i = 0; i < 5; i++) assertThat(tell(amina, null, true).getStatus()).isEqualTo(200);
        assertThat(tell(amina, null, true).getStatus()).isEqualTo(400);
        assertThat(tell(mary, null, true).getStatus()).isEqualTo(200);
    }

    @Test
    void withoutAProblemThereIsNothingToSend() throws Exception {
        finished();
        assertThat(tell(mary, "Hello", false).getStatus()).isEqualTo(409);
    }

    // ---- deciding

    @ParameterizedTest(name = "refund {0}: commission {1}, provider {2}")
    @CsvSource({"0, 250, 2250, COMPLETED, PAY", "1000, 150, 1350, COMPLETED, SPLIT", "2500, 0, 0, CANCELLED, REFUND"})
    void theAdminOnlyEntersTheRefund(int refund, int commission, int provider, String end, String outcome) throws Exception {
        disputed();
        later(Duration.ofHours(24));
        sms.reset();
        assertThat(settle(refund).getStatus()).isEqualTo(200);
        assertThat(status()).isEqualTo(end);
        assertThat(balance()).isEqualTo(new Ledger.Balance(2500, refund, 0, 0, provider, commission, 0));
        assertThat(db.queryForObject("SELECT outcome FROM cases WHERE id = ?", String.class, caseId())).isEqualTo(outcome);
        assertThat(smsTo(AMINA)).contains("One room was not done");
        assertThat(smsTo(MARY)).contains("One room was not done");
        assertThat(view(amina, "problem.decision.reason")).isEqualTo("One room was not done");
        assertThat(view(mary, "problem.decision.refundKes")).isEqualTo("" + refund);
        if (provider > 0) assertThat(view(mary, "youGetKes")).isEqualTo("" + provider);
        assertThat(settle(refund).getStatus()).as("only once").isEqualTo(409);
    }

    @ParameterizedTest
    @CsvSource({"-1", "2501"})
    void impossibleRefundsAreRefused(int refund) throws Exception {
        disputed();
        later(Duration.ofHours(24));
        assertThat(settle(refund).getStatus()).isEqualTo(400);
        assertThat(cases("decide", "{\"outcome\":\"SETTLE\",\"reason\":\"x\"}").getStatus()).isEqualTo(400);
        assertThat(cases("decide", "{\"outcome\":\"SETTLE\",\"refundKes\":0}").getStatus()).as("no reason").isEqualTo(400);
        assertThat(balance().held()).isEqualTo(2500);
    }

    @Test
    void aSplitQuoteJobFollowsTheExample() throws Exception {
        labourPaid();
        assertThat(post("problem", amina, REPORT).getStatus()).isEqualTo(200);
        later(Duration.ofHours(24));
        assertThat(settle(1000).getStatus()).isEqualTo(200);
        assertThat(balance()).isEqualTo(new Ledger.Balance(3000, 1000, 0, 0, 1800, 200, 0));
    }

    @Test
    void onlyTheCallOutFeeKeptMeansNoCommission() throws Exception {
        labourPaid();
        post("problem", amina, REPORT);
        later(Duration.ofHours(24));
        settle(2500);
        assertThat(balance()).isEqualTo(new Ledger.Balance(3000, 2500, 0, 0, 500, 0, 0));
    }

    /** Commission is 10 percent, so of 3,334 the provider gets 3,001. */
    @ParameterizedTest
    @CsvSource({"3333, 200", "3334, 202"})
    void above3000ASecondAdminMustAgree(int price, int expected) throws Exception {
        started(price, "FIXED");
        finish();
        post("problem", amina, REPORT);
        later(Duration.ofHours(24));
        assertThat(settle(0).getStatus()).isEqualTo(expected);
        assertThat(status()).isEqualTo(expected == 200 ? "COMPLETED" : "DISPUTED");
        if (expected == 200) return;
        assertThat(smsTo("+254711000009")).contains("3,001");
        String approve = "admin/approvals/" + read(people.get("admin/approvals", admin), "$[0].id") + "/approve";
        assertThat(people.post(approve, admin, "{\"reason\":\"Me again\"}").getStatus()).isEqualTo(403);
        assertThat(people.post(approve, secondAdmin(), "{\"reason\":\"I agree\"}").getStatus()).isEqualTo(200);
        assertThat(payout()).isEqualTo(3001);
        assertThat(view(amina, "problem.decision.reason")).isEqualTo("One room was not done");
    }

    @Test
    void withoutASecondAdminItHappensAfter24Hours() throws Exception {
        started(4000, "FIXED");
        finish();
        post("problem", amina, REPORT);
        later(Duration.ofHours(24));
        assertThat(settle(500).getStatus()).isEqualTo(202);
        later(Duration.ofHours(24).minusSeconds(1));
        assertThat(balance().held()).isEqualTo(4000);
        later(Duration.ofSeconds(1));
        assertThat(balance()).isEqualTo(new Ledger.Balance(4000, 500, 0, 0, 3150, 350, 0));
    }

    @Test
    void withTwoAdminsSilenceIsNeverAYes() throws Exception {
        started(4000, "FIXED");
        finish();
        post("problem", amina, REPORT);
        later(Duration.ofHours(24));
        String second = secondAdmin();
        assertThat(settle(500).getStatus()).isEqualTo(202);
        assertThat(read(people.get("admin/approvals", admin), "$[0].askedByName")).isEqualTo(db.queryForObject("SELECT full_name FROM users WHERE phone_number = '+254711000009'", String.class));
        assertThat(read(people.get("admin/approvals", admin), "$[0].runsAt")).as("never by itself").isNull();
        assertThat(read(people.get("admin/queue", admin), "$[?(@.kind=='APPROVAL')].name")).contains(db.queryForObject("SELECT full_name FROM users WHERE phone_number = '+254711000009'", String.class));
        sms.reset();
        later(Duration.ofHours(12).minusSeconds(1));
        assertThat(sms.messages()).isEmpty();
        later(Duration.ofSeconds(1));
        later(Duration.ofMinutes(5));
        assertThat(sms.messages()).as("one reminder, only to the other admin").singleElement().extracting("phoneNumber").isEqualTo("+254711000019");
        sms.reset();
        later(Duration.ofHours(12));
        later(Duration.ofHours(1));
        assertThat(sms.messages()).as("then the owner, once").singleElement().extracting("phoneNumber").isEqualTo("+254711000009");
        later(Duration.ofDays(30));
        assertThat(balance().held()).isEqualTo(4000);
        String approve = "admin/approvals/" + read(people.get("admin/approvals", admin), "$[0].id") + "/approve";
        assertThat(people.post(approve, second, "{\"reason\":\"I agree\"}").getStatus()).isIn(200, 401);
    }

    private String secondAdmin() {
        return tokenOf(db.queryForObject("INSERT INTO users (full_name, phone_number, password_hash, role) VALUES ('Second', '+254711000019', 'x', 'ADMIN') RETURNING id", UUID.class));
    }

    // ---- held payouts

    @Test
    void aSilentClientIsCalledTwiceBeforePaying() throws Exception {
        held();
        assertThat(error(settle(0))).isEqualTo("CONTACT_FIRST");
        assertThat(people.post("admin/cases/" + caseId() + "/contact-attempts", mary, "{\"reached\":false,\"note\":\"x\"}").getStatus()).isEqualTo(403);
        assertThat(called(false).getStatus()).isEqualTo(204);
        assertThat(error(settle(0))).isEqualTo("CONTACT_FIRST");
        called(false);
        assertThat(settle(0).getStatus()).isEqualTo(200);
        assertThat(payout()).isEqualTo(2250);
    }

    @Test
    void aClientWhoSaysItIsFineIsEnough() throws Exception {
        held();
        called(true);
        assertThat(settle(0).getStatus()).isEqualTo(200);
    }

    @Test
    void takingMoneyBackNeedsBothSidesFirst() throws Exception {
        held();
        called(true);
        assertThat(error(settle(500))).isEqualTo("ASK_FIRST");
        assertThat(cases("ask-evidence", null).getStatus()).isEqualTo(204);
        assertThat(cases("ask-evidence", null).getStatus()).as("once").isEqualTo(409);
        assertThat(smsTo(AMINA)).contains("24 hours");
        assertThat(smsTo(MARY)).contains("24 hours");
        assertThat(error(settle(500))).isEqualTo("WAITING_FOR_ANSWER");
        assertThat(tell(mary, "I was there for 3 hours", false).getStatus()).isEqualTo(200);
        assertThat(view(mary, "work.payday.decideBy")).isEqualTo("2027-01-11T10:00:00Z");
        later(Duration.ofHours(24));
        assertThat(settle(500).getStatus()).isEqualTo(200);
        assertThat(balance()).isEqualTo(new Ledger.Balance(2500, 500, 0, 0, 1800, 200, 0));
    }

    @Test
    void theClientCanStillReportAProblemWhileItIsHeld() throws Exception {
        held();
        assertThat(post("problem", amina, REPORT).getStatus()).isEqualTo(200);
        assertThat(cases("HELD_PAYOUT")).isZero();
        assertThat(cases("DISPUTE")).isEqualTo(1);
    }

    @ParameterizedTest
    @CsvSource({"0, 2", "500, 0"})
    void approvedJobsCountForANewProvider(int refund, int counted) throws Exception {
        confirmedJobs(1, 1, "CONFIRM", "CLIENT");
        disputed();
        later(Duration.ofHours(24));
        settle(refund);
        int now = db.queryForObject("SELECT count(DISTINCT j.client_id) FROM jobs j WHERE j.provider_id = ? AND j.status = 'COMPLETED'", Integer.class, maryId);
        assertThat(now).isEqualTo(2);
        db.update("UPDATE settings SET value = 2 WHERE key = 'new_provider_jobs'");
        try {
            started(2500, "FIXED");
            finish();
            later(Duration.ofHours(48));
            assertThat(status()).as("known only when it was fully approved").isEqualTo(counted == 2 ? "COMPLETED" : "AWAITING_CONFIRMATION");
        } finally {
            db.update("UPDATE settings SET value = starting_value WHERE key = 'new_provider_jobs'");
        }
    }

    // ---- deadlines

    @Test
    void adminsAreWarnedOnce4HoursBefore() throws Exception {
        held();
        later(Duration.ofHours(20).minusSeconds(1));
        assertThat(smsTo("+254711000009")).isEmpty();
        later(Duration.ofSeconds(1));
        later(Duration.ofHours(1));
        assertThat(sms.messages().stream().filter(m -> m.phoneNumber().equals("+254711000009"))).hasSize(1);
        later(Duration.ofDays(20));
        assertThat(payout()).as("a missed deadline never pays").isZero();
    }

    // ---- freezing

    @Test
    void whileFrozenNoMoneyMoves() throws Exception {
        knownProvider();
        finished();
        assertThat(people.post("admin/jobs/" + job + "/freeze", amina, "{\"reason\":\"x\"}").getStatus()).isEqualTo(403);
        assertThat(admins("freeze").getStatus()).isEqualTo(204);
        assertThat(view(amina, "frozen")).isEqualTo("true");
        assertThat(error(post("confirm", amina, null))).isEqualTo("JOB_FROZEN");
        assertThat(steps(amina)).doesNotContain("CONFIRM").contains("REPORT_PROBLEM");
        later(Duration.ofHours(49));
        assertThat(status()).isEqualTo("AWAITING_CONFIRMATION");
        post("problem", amina, REPORT);
        later(Duration.ofHours(24));
        assertThat(error(settle(0))).isEqualTo("JOB_FROZEN");
        assertThat(admins("unfreeze").getStatus()).isEqualTo(204);
        assertThat(settle(500).getStatus()).isEqualTo(200);
        admins("freeze");
        payouts.run();
        refunds.run();
        assertThat(moneyOut()).as("decided money waits too").containsExactly("READY", "READY");
        admins("unfreeze");
        payouts.run();
        refunds.run();
        assertThat(moneyOut()).containsExactly("SENT", "SENT");
    }

    private List<String> moneyOut() {
        return db.queryForList("SELECT status FROM payouts WHERE job_id = ? UNION ALL SELECT status FROM refunds WHERE job_id = ?", String.class, job, job);
    }

    @Test
    void aFrozenDecisionWaitsForUnfreezing() throws Exception {
        started(4000, "FIXED");
        finish();
        post("problem", amina, REPORT);
        later(Duration.ofHours(24));
        settle(0);
        admins("freeze");
        later(Duration.ofHours(30));
        assertThat(balance().held()).isEqualTo(4000);
        admins("unfreeze");
        later(Duration.ZERO);
        assertThat(payout()).isEqualTo(3600);
    }

    // ---- the queue

    @Test
    void oneQueueWithTheEarliestDeadlineFirst() throws Exception {
        String queue = "admin/queue";
        assertThat(people.get(queue, null).getStatus()).isEqualTo(401);
        assertThat(people.get(queue, amina).getStatus()).isEqualTo(403);
        assertThat(people.get(queue, mary).getStatus()).isEqualTo(403);
        held();                                                             // due in 24 hours
        db.update("INSERT INTO provider_applications (provider_id, status, submitted_at) VALUES (?, 'PENDING', ?)", maryId,
                java.sql.Timestamp.from(clock.instant().minus(Duration.ofHours(10))));    // due in 14 hours
        UUID other = testJob("COMPLETED", aminaId, maryId);
        db.update("INSERT INTO payouts (job_id, provider_id, amount_kes, reason, status, created_at) VALUES (?, ?, 700, 'WORK', 'FAILED', ?)", other, maryId,
                java.sql.Timestamp.from(clock.instant().minus(Duration.ofHours(20))));    // due in 4 hours
        db.update("INSERT INTO differences (kind, source_id, job_id, text, found_at) VALUES ('PAYMENT', ?, ?, 'x', ?)", other, other,
                java.sql.Timestamp.from(clock.instant().minus(Duration.ofHours(5))));     // due in 19 hours
        var answer = people.get(queue, admin);
        List<String> kinds = com.jayway.jsonpath.JsonPath.read(answer.getContentAsString(), "$[*].kind");
        assertThat(kinds).containsExactly("PAYOUT", "APPLICATION", "DIFFERENCE", "HELD_PAYOUT");
        List<String> groups = com.jayway.jsonpath.JsonPath.read(answer.getContentAsString(), "$[*].group");
        assertThat(groups).containsExactly("MONEY", "PEOPLE", "MONEY", "MONEY");
        assertThat(read(answer, "$[3].reasons")).contains("NEW_PROVIDER");
        assertThat(read(answer, "$[3].amountKes")).isEqualTo("2500");
        assertThat(read(answer, "$[1].name")).isEqualTo("Mary Wanjiku");
    }

    @Test
    void openJobsOfASuspendedProviderAreInTheQueue() throws Exception {
        db.update("DELETE FROM jobs WHERE id = ?", job); // the one from the setup
        finished();
        people.post("admin/providers/" + maryId + "/suspend", admin, "{\"reason\":\"Complaints\"}");
        var answer = people.get("admin/queue", admin);
        assertThat(read(answer, "$[0].kind")).isEqualTo("SUSPENDED");
        assertThat(read(answer, "$[0].jobId")).isEqualTo(job.toString());
        assertThat(read(answer, "$[0].dueAt")).isEqualTo("2027-01-07T10:00:00Z");
    }

    @Test
    void theAdminSeesTheWholeHistoryOfAJob() throws Exception {
        disputed();
        assertThat(people.get("admin/jobs/" + job, amina).getStatus()).isEqualTo(403);
        int before = db.queryForObject("SELECT count(*) FROM admin_actions", Integer.class);
        var answer = people.get("admin/jobs/" + job, admin);
        List<String> steps = com.jayway.jsonpath.JsonPath.read(answer.getContentAsString(), "$.events[*].step");
        assertThat(steps).contains("ARRIVE", "FINISH", "REPORT_PROBLEM");
        assertThat(read(answer, "$.money.held")).isEqualTo("2500");
        assertThat(read(answer, "$.cases[0].kind")).isEqualTo("DISPUTE");
        assertThat(read(people.get("admin/cases/" + caseId(), admin), "$.heldKes")).isEqualTo("2500");
        assertThat(read(people.get("admin/cases/" + caseId(), admin), "$.commissionPercent")).isEqualTo("10");
        assertThat(db.queryForObject("SELECT count(*) FROM admin_actions", Integer.class)).as("looking changes nothing").isEqualTo(before);
    }
}
