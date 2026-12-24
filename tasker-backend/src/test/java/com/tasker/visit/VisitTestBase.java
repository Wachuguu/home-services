package com.tasker.visit;

import com.tasker.payment.Ledger;
import com.tasker.payment.PaymentCheck;
import com.tasker.payment.PaymentChecks;
import com.tasker.support.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static com.tasker.support.People.read;
import static org.assertj.core.api.Assertions.assertThat;

/** Amina paid KES 2,500 for Mary to come on Wednesday at 10:00 in Nairobi. The place is near the middle of Ongata Rongai. */
abstract class VisitTestBase extends IntegrationTest {

    static final Instant TEN = Instant.parse("2027-01-06T07:00:00Z");
    static final String AT_THE_DOOR = "{\"latitude\":-1.3958,\"longitude\":36.7620,\"accuracyM\":20}";
    static final String FIVE_KM_AWAY = "{\"latitude\":-1.4408,\"longitude\":36.7620,\"accuracyM\":20}";
    static final String THIRTY_KM_AWAY = "{\"latitude\":-1.6658,\"longitude\":36.7620,\"accuracyM\":20}";

    @Autowired PaymentChecks checks;
    @Autowired Ledger ledger;
    @Autowired VisitDeadlines deadlines;

    String amina, mary, admin;
    UUID aminaId, maryId, adminId, job;

    @BeforeEach
    void paid() throws Exception {
        amina = people.verified("Amina Yusuf", "0711000001", "CLIENT");
        mary = people.verified("Mary Wanjiku", "0711000002", "PROVIDER");
        aminaId = UUID.fromString(read(people.get("me", amina), "$.id"));
        maryId = UUID.fromString(read(people.get("me", mary), "$.id"));
        admin = adminToken();
        adminId = db.queryForObject("SELECT id FROM users WHERE role = 'ADMIN'", UUID.class);
        job = booked(2500, "FIXED");
        sms.reset();
    }

    /** Walks the real way: a charge, a prompt, and M-Pesa's confirmation. */
    UUID booked(int price, String type) throws Exception {
        job = testJob("ACCEPTED", aminaId, maryId);
        db.update("UPDATE jobs SET late_cancel_kes = 300, late_cancel_percent = 30, price_kes = ?, pricing_type = ?, size_id = CASE WHEN ? = 'FIXED' THEN size_id END, "
                + "hours = CASE WHEN ? = 'HOURLY' THEN 2 END, pay_by = ?, location = ST_SetSRID(ST_MakePoint(36.7620, -1.3958), 4326)::geography WHERE id = ?",
                price, type, type, type, java.sql.Timestamp.from(clock.instant().plusSeconds(1800)), job);
        db.update("UPDATE charges SET amount_kes = ? WHERE job_id = ?", price, job);
        pay();
        return job;
    }

    void pay() throws Exception {
        UUID charge = db.queryForObject("SELECT id FROM charges WHERE job_id = ? AND status = 'OPEN'", UUID.class, job);
        assertThat(people.post("jobs/" + job + "/payments", amina, "{\"chargeId\":\"" + charge + "\",\"phoneNumber\":\"0711000001\"}",
                UUID.randomUUID().toString()).getStatus()).isEqualTo(202);
        mpesa.truth(mpesa.requests("PAYMENT").getLast().id(), new PaymentCheck.Paid());
        clock.advance(Duration.ofSeconds(30));
        checks.run();
        assertThat(status()).isEqualTo("BOOKED");
    }

    /** Moves the clock. Logins last 15 minutes, so everybody logs in again. */
    void at(Instant time) {
        clock.advance(Duration.between(clock.instant(), time));
        amina = tokenOf(aminaId);
        mary = tokenOf(maryId);
        admin = tokenOf(adminId);
    }

    void minutesAfterTen(int minutes) {
        at(TEN.plus(Duration.ofMinutes(minutes)));
    }

    MockHttpServletResponse post(String step, String token, String body) throws Exception {
        return people.post("jobs/" + job + "/" + step, token, body);
    }

    MockHttpServletResponse setOff(String location) throws Exception {
        return post("set-off", mary, "{\"location\":" + location + "}");
    }

    MockHttpServletResponse arrive(String code, String location) throws Exception {
        return post("arrive", mary, "{\"code\":\"" + code + "\",\"location\":" + location + "}");
    }

    String code() throws Exception {
        return read(people.get("jobs/" + job + "/code", amina), "$.code");
    }

    String wrongCode() throws Exception {
        return code().equals("0000") ? "1111" : "0000";
    }

    String status() {
        return db.queryForObject("SELECT status FROM jobs WHERE id = ?", String.class, job);
    }

    String error(MockHttpServletResponse answer) throws Exception {
        return read(answer, "$.code");
    }

    Ledger.Balance balance() {
        return ledger.of(job);
    }

    String smsTo(String phone) {
        return sms.messages().stream().filter(m -> m.phoneNumber().equals(phone)).map(m -> m.text()).reduce("", (a, b) -> a + "\n" + b);
    }

    static final String AMINA = "+254711000001", MARY = "+254711000002";
}
