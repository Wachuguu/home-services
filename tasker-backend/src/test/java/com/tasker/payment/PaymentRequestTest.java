package com.tasker.payment;

import com.tasker.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** A payment request must never look better than M-Pesa's own answer. */
class PaymentRequestTest extends IntegrationTest {

    @Test
    void acceptedRequestIsWaitingNotPaid() throws Exception {
        String client = registerAndGetToken();
        String job = createJob(client);

        pay(client, job).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PENDING"));

        assertThat(mpesa.requests()).hasSize(1);
        assertThat(jobStatus(job)).isEqualTo("REQUESTED");
    }

    @Test
    void refusedRequestIsAnErrorAndSavesNoPayment() throws Exception {
        String client = registerAndGetToken();
        String job = createJob(client);
        mpesa.nextAnswer(new GatewayResult.Rejected("test"));

        pay(client, job).andExpect(status().isServiceUnavailable());

        assertThat(db.queryForObject("SELECT count(*) FROM payments", Integer.class)).isZero();
    }

    @Test
    void unclearAnswerIsKeptAsWaiting() throws Exception {
        String client = registerAndGetToken();
        String job = createJob(client);
        mpesa.nextAnswer(new GatewayResult.Unknown("test"));

        pay(client, job).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PENDING"));

        assertThat(jobStatus(job)).isEqualTo("REQUESTED");
    }

    private org.springframework.test.web.servlet.ResultActions pay(String token, String job) throws Exception {
        return mvc.perform(post("/api/payments/initiate").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"jobId":"%s","phoneNumber":"254711000001","amount":1500}""".formatted(job)));
    }

    private String registerAndGetToken() throws Exception {
        return read(mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content("""
                {"email":"amina@example.com","password":"long enough password","fullName":"Amina",
                 "phoneNumber":"0711000001","role":"CLIENT"}""")).andExpect(status().isCreated()), "$.token");
    }

    private String createJob(String token) throws Exception {
        Integer service = db.queryForObject("SELECT min(id) FROM services WHERE visible", Integer.class);
        return read(mvc.perform(post("/api/jobs").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"categoryId":%d,"title":"Test job","latitude":-1.39,"longitude":36.76}""".formatted(service)))
                .andExpect(status().isCreated()), "$.id");
    }

    private String jobStatus(String job) {
        return db.queryForObject("SELECT status FROM jobs WHERE id = ?::uuid", String.class, job);
    }

    private static String read(org.springframework.test.web.servlet.ResultActions result, String path) throws Exception {
        return com.jayway.jsonpath.JsonPath.read(result.andReturn().getResponse().getContentAsString(), path);
    }
}
