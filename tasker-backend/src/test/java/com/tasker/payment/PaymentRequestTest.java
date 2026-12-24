package com.tasker.payment;

import com.tasker.support.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.UUID;

import static com.tasker.support.People.read;
import static org.assertj.core.api.Assertions.assertThat;

/** A payment request must never look better than M-Pesa's own answer, and never uses a price sent by the app. */
class PaymentRequestTest extends IntegrationTest {

    private String client;
    private UUID job;

    @BeforeEach
    void maryAccepted() throws Exception {
        client = people.verified("Amina", "0711000001", "CLIENT");
        UUID mary = UUID.fromString(read(people.get("me", people.verified("Mary", "0711000002", "PROVIDER")), "$.id"));
        job = testJob("ACCEPTED", UUID.fromString(read(people.get("me", client), "$.id")), mary);
    }

    @Test
    void acceptedRequestIsWaitingNotPaid() throws Exception {
        MockHttpServletResponse answer = pay();
        assertThat(answer.getStatus()).isEqualTo(200);
        assertThat(read(answer, "$.status")).isEqualTo("PENDING");
        assertThat(mpesa.requests()).hasSize(1);
        assertThat(db.queryForObject("SELECT amount FROM payments", Integer.class)).as("the agreed price, not the 1 the app sent").isEqualTo(2500);
        assertThat(status()).isEqualTo("ACCEPTED");
    }

    @Test
    void refusedRequestIsAnErrorAndSavesNoPayment() throws Exception {
        mpesa.nextAnswer(new GatewayResult.Rejected("test"));
        assertThat(pay().getStatus()).isEqualTo(503);
        assertThat(db.queryForObject("SELECT count(*) FROM payments", Integer.class)).isZero();
    }

    @Test
    void unclearAnswerIsKeptAsWaiting() throws Exception {
        mpesa.nextAnswer(new GatewayResult.Unknown("test"));
        assertThat(read(pay(), "$.status")).isEqualTo("PENDING");
        assertThat(status()).isEqualTo("ACCEPTED");
    }

    private MockHttpServletResponse pay() throws Exception {
        return people.post("payments/initiate", client, """
                {"jobId":"%s","phoneNumber":"254711000001","amount":1}""".formatted(job));
    }

    private String status() {
        return db.queryForObject("SELECT status FROM jobs WHERE id = ?", String.class, job);
    }
}
