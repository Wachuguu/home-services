package com.tasker.visit;

import com.tasker.payment.PaymentCheck;
import com.tasker.support.People;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import javax.imageio.ImageIO;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;

/** Mary entered the code at 10:00, so the work or the inspection has begun. */
abstract class WorkTestBase extends VisitTestBase {

    @Autowired com.tasker.work.WorkDeadlines workDeadlines;

    void started(int price, String type) throws Exception {
        booked(price, type);
        at(TEN);
        assertThat(arrive(code(), AT_THE_DOOR).getStatus()).isEqualTo(200);
        sms.reset();
    }

    int size(String name) {
        return db.queryForObject("SELECT id FROM service_sizes WHERE service_id = ? AND name = ?", Integer.class, cleaning(), name);
    }

    void marysPrice(String size, int kes) {
        db.update("INSERT INTO provider_prices (provider_id, service_id, size_id, price_kes) VALUES (?, ?, ?, ?)", maryId, cleaning(), size(size), kes);
    }

    static byte[] photo() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(40, 30, BufferedImage.TYPE_INT_RGB), "jpg", out);
        return out.toByteArray();
    }

    MockHttpServletResponse form(String step, String token, boolean withPhoto, Map<String, String> fields) throws Exception {
        var call = multipart("/api/v1/jobs/" + job + "/" + step);
        if (withPhoto) call.file(new MockMultipartFile("file", "x.jpg", "image/jpeg", photo()));
        fields.forEach(call::param);
        call.header("Authorization", "Bearer " + token);
        return mvc.perform(call).andReturn().getResponse();
    }

    MockHttpServletResponse change(String token, boolean withPhoto, String... fields) throws Exception {
        Map<String, String> all = new java.util.HashMap<>();
        for (int i = 0; i < fields.length; i += 2) all.put(fields[i], fields[i + 1]);
        return form("changes", token, withPhoto, all);
    }

    /** The latest change or quote. */
    String change(String column) {
        return db.queryForObject("SELECT " + column + "::text FROM changes WHERE job_id = ? ORDER BY sent_at DESC, id LIMIT 1", String.class, job);
    }

    MockHttpServletResponse answer(String what, String token, String body) throws Exception {
        return post("changes/" + change("id") + "/" + what, token, body);
    }

    /** Pays what is open now, and M-Pesa confirms it 30 seconds later. */
    void payDue(int expected) throws Exception {
        assertThat(People.read(people.get("jobs/" + job + "/payments", amina), "$.dueKes")).isEqualTo("" + expected);
        askPhone();
        confirm();
    }

    void askPhone() throws Exception {
        UUID charge = db.queryForObject("SELECT id FROM charges WHERE job_id = ? AND status = 'OPEN'", UUID.class, job);
        assertThat(people.post("jobs/" + job + "/payments", amina, "{\"chargeId\":\"" + charge + "\",\"phoneNumber\":\"0711000001\"}",
                UUID.randomUUID().toString()).getStatus()).isEqualTo(202);
    }

    void confirm() {
        mpesa.truth(mpesa.requests("PAYMENT").getLast().id(), new PaymentCheck.Paid());
        clock.advance(Duration.ofSeconds(30));
        checks.run();
    }

    String view(String token, String path) throws Exception {
        return People.read(people.get("jobs/" + job, token), "$." + path);
    }

    /** The app hides what is not possible. */
    java.util.List<String> steps(String token) throws Exception {
        return com.jayway.jsonpath.JsonPath.read(people.get("jobs/" + job, token).getContentAsString(), "$.steps");
    }

    int cases(String kind) {
        return db.queryForObject("SELECT count(*) FROM cases WHERE job_id = ? AND kind = ? AND status = 'OPEN'", Integer.class, job, kind);
    }

    MockHttpServletResponse decide(String kind, String outcome) throws Exception {
        return people.post("admin/cases/" + db.queryForObject("SELECT id FROM cases WHERE job_id = ? AND kind = ? AND status = 'OPEN'", UUID.class, job, kind)
                + "/decide", admin, "{\"outcome\":\"" + outcome + "\",\"reason\":\"Checked both sides\"}");
    }

    int payout() {
        return db.queryForObject("SELECT coalesce(sum(amount_kes), 0) FROM payouts WHERE job_id = ?", Integer.class, job);
    }

    /** Amina opens the job in the app. */
    void seen() throws Exception {
        assertThat(people.get("jobs/" + job, amina).getStatus()).isEqualTo(200);
    }

    /** Mary has worked before, so she does not count as new. */
    void knownProvider() {
        confirmedJobs(3, 3, "CONFIRM", "CLIENT");
    }

    void confirmedJobs(int jobs, int clients, String step, String role) {
        java.util.List<UUID> people = new java.util.ArrayList<>();
        for (int i = 0; i < clients; i++) {
            people.add(db.queryForObject("INSERT INTO users (full_name, phone_number, password_hash, role) VALUES ('Earlier client', ?, 'x', 'CLIENT') RETURNING id",
                    UUID.class, "+25472200000" + i));
        }
        for (int i = 0; i < jobs; i++) {
            db.update("INSERT INTO job_events (job_id, at, role, step, from_status, to_status) VALUES (?, now(), ?, ?, 'AWAITING_CONFIRMATION', 'COMPLETED')",
                    testJob("COMPLETED", people.get(i % clients), maryId), role, step);
        }
    }

    // ---- quote jobs

    /** Fee 500, labour 3,000, and the labour is paid. */
    void quoteAfter(Duration time) throws Exception {
        started(500, "QUOTE");
        at(TEN.plus(time));
        assertThat(quote(3000).getStatus()).isEqualTo(200);
        assertThat(answer("approve", amina, null).getStatus()).isEqualTo(200);
        payDue(2500);
    }

    MockHttpServletResponse quote(int labour) throws Exception {
        return post("quote", mary, "{\"labour\":" + labour + ",\"note\":\"New tap and seal\"}");
    }

    /** Fee 500, labour 3,000, and Amina paid the other 2,500. */
    void labourPaid() throws Exception {
        started(500, "QUOTE");
        assertThat(quote(3000).getStatus()).isEqualTo(200);
        assertThat(answer("approve", amina, null).getStatus()).isEqualTo(200);
        payDue(2500);
        assertThat(status()).isEqualTo("IN_PROGRESS");
    }
}
