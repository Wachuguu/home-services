package com.tasker.job;

import com.tasker.support.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** SYS-01: a job is private. Each row is an attack on someone else's job. */
class JobOwnershipTest extends IntegrationTest {

    private UUID owner, worker, strangerClient, strangerProvider, job;

    @BeforeEach
    void aminaHasAJobWithDan() {
        owner = user("Amina", "+254711000001", "CLIENT");
        worker = user("Dan", "+254711000002", "PROVIDER");
        strangerClient = user("Eve", "+254711000003", "CLIENT");
        strangerProvider = user("Sam", "+254711000004", "PROVIDER");
    }

    /** Every address that takes a job, from the job's own steps to its money. */
    private static final String EVERY_STEP = """
            GET,    jobs/{id},                        ACCEPTED
            PATCH,  jobs/{id},                        REQUESTED
            GET,    jobs/{id}/providers,              REQUESTED
            POST,   jobs/{id}/invitations,            REQUESTED
            DELETE, jobs/{id}/invitations/current,    REQUESTED
            POST,   jobs/{id}/accept,                 REQUESTED
            POST,   jobs/{id}/decline,                REQUESTED
            POST,   jobs/{id}/questions,              REQUESTED
            POST,   jobs/{id}/questions/{id}/answer,  REQUESTED
            GET,    jobs/{id}/photos/{id},            REQUESTED
            DELETE, jobs/{id}/photos/{id},            REQUESTED
            POST,   jobs/{id}/withdraw,               ACCEPTED
            POST,   jobs/{id}/cancel,                 ACCEPTED
            POST,   jobs/{id}/payments,               ACCEPTED
            GET,    jobs/{id}/payments,               ACCEPTED
            GET,    jobs/{id}/refunds,                ACCEPTED
            GET,    jobs/{id}/contact,                BOOKED
            """;

    @ParameterizedTest(name = "a stranger cannot {0} {1} ({2})")
    @CsvSource(textBlock = EVERY_STEP)
    void strangersAreBlocked(HttpMethod method, String path, String status) throws Exception {
        job = testJob(status, owner, worker);
        String before = everything();
        for (UUID stranger : new UUID[]{strangerClient, strangerProvider}) {
            MockHttpServletResponse real = call(stranger, method, path, job);
            MockHttpServletResponse invented = call(stranger, method, path, UUID.randomUUID());

            assertThat(real.getStatus()).isEqualTo(404);
            assertThat(real.getContentAsString()).as("looks exactly like a job that does not exist")
                    .isEqualTo(invented.getContentAsString()).doesNotContain("Amina", "Dan");
        }
        assertThat(everything()).as("nothing changed").isEqualTo(before);
        assertThat(mpesa.requests()).as("no money was asked for").isEmpty();
        assertThat(sms.messages()).isEmpty();
    }

    @ParameterizedTest(name = "nobody without a login can {0} {1}")
    @CsvSource(textBlock = EVERY_STEP)
    void withoutALoginNothingOpens(HttpMethod method, String path, String status) throws Exception {
        assertThat(call(null, method, path, testJob(status, owner, worker)).getStatus()).isEqualTo(401);
    }

    @ParameterizedTest(name = "{0} gets {4} for {1} {2} ({3})")
    @CsvSource({
            "owner,  POST,   jobs/{id}/accept,              REQUESTED, 403",
            "owner,  POST,   jobs/{id}/decline,             REQUESTED, 403",
            "owner,  POST,   jobs/{id}/questions,           REQUESTED, 403",
            "owner,  POST,   jobs/{id}/withdraw,            ACCEPTED,  403",
            "worker, PATCH,  jobs/{id},                     REQUESTED, 403",
            "worker, GET,    jobs/{id}/providers,           REQUESTED, 403",
            "worker, POST,   jobs/{id}/invitations,         REQUESTED, 403",
            "worker, DELETE, jobs/{id}/invitations/current, REQUESTED, 403",
            "worker, POST,   jobs/{id}/cancel,              REQUESTED, 403",
            "worker, POST,   jobs/{id}/cancel,              ACCEPTED,  403",
            "worker, POST,   jobs/{id}/payments,           ACCEPTED,  403",
            "worker, GET,    jobs/{id}/payments,           ACCEPTED,  403",
            "admin,  POST,   jobs/{id}/invitations,         REQUESTED, 403",
            "admin,  POST,   jobs/{id}/accept,              REQUESTED, 403",
            "admin,  POST,   jobs/{id}/withdraw,            ACCEPTED,  403",
            "admin,  POST,   jobs/{id}/cancel,              ACCEPTED,  403",
            "admin,  POST,   jobs/{id}/payments,           ACCEPTED,  403",
            "admin,  GET,    jobs/{id},                     ACCEPTED,  200",
            "admin,  GET,    jobs/{id}/payments,           ACCEPTED,  200",
            "worker, GET,    jobs/{id},                     REQUESTED, 200",
            "worker, GET,    jobs/{id},                     ACCEPTED,  200",
            "worker, POST,   jobs/{id}/accept,              REQUESTED, 200",
            "worker, POST,   jobs/{id}/decline,             REQUESTED, 204",
            "worker, POST,   jobs/{id}/withdraw,            ACCEPTED,  204",
            "owner,  GET,    jobs/{id},                     ACCEPTED,  200",
            "owner,  GET,    jobs/{id}/payments,           ACCEPTED,  200",
            "owner,  GET,    jobs/{id}/refunds,             ACCEPTED,  200",
            "worker, GET,    jobs/{id}/refunds,             ACCEPTED,  403",
            "owner,  POST,   jobs/{id}/cancel,              ACCEPTED,  200",
            // Paid jobs wait for the refund rules, so no money can be lost by leaving early.
            "owner,  POST,   jobs/{id}/cancel,              BOOKED,    409",
            "worker, POST,   jobs/{id}/withdraw,            BOOKED,    204"})
    void eachRoleCanDoItsOwnPartOnly(String who, HttpMethod method, String path, String status, int expected) throws Exception {
        job = testJob(status, owner, worker);
        UUID user = switch (who) {
            case "owner" -> owner;
            case "worker" -> worker;
            default -> user("Boss", "+254711000009", "ADMIN");
        };
        String before = everything();

        assertThat(call(user, method, path, job).getStatus()).isEqualTo(expected);

        if (expected >= 300) {
            assertThat(everything()).isEqualTo(before);
        }
    }

    @Test
    void theListShowsOnlyMyOwnJobs() throws Exception {
        job = testJob("ACCEPTED", owner, worker);
        assertThat(call(owner, HttpMethod.GET, "jobs", job).getContentAsString()).contains(job.toString());
        assertThat(call(worker, HttpMethod.GET, "jobs", job).getContentAsString()).contains(job.toString());
        assertThat(call(strangerClient, HttpMethod.GET, "jobs", job).getContentAsString()).isEqualTo("[]");
        assertThat(call(strangerProvider, HttpMethod.GET, "jobs", job).getContentAsString()).isEqualTo("[]");
        assertThat(call(strangerProvider, HttpMethod.GET, "me/requests", job).getContentAsString()).isEqualTo("[]");
    }

    private MockHttpServletResponse call(UUID user, HttpMethod method, String path, UUID id) throws Exception {
        String token = user == null ? null : tokenOf(user);
        if (path.endsWith("/payments") && method == HttpMethod.POST && token != null) {
            return people.post(path.replace("{id}", id.toString()), token, "{\"chargeId\":\"" + id + "\",\"phoneNumber\":\"0711000003\"}", "key");
        }
        return people.call(method, path.replace("{id}", id.toString()), token, method == HttpMethod.GET ? null : """
                {"jobId":"%s","providerId":"%s","shownPrice":2500,"phoneNumber":"254711000003","questionId":1,"answer":"Yes"}""".formatted(id, worker));
    }

    private String everything() {
        return db.queryForList("SELECT * FROM jobs").toString() + db.queryForList("SELECT * FROM job_invitations")
                + db.queryForList("SELECT * FROM job_questions") + db.queryForList("SELECT * FROM payment_attempts") + db.queryForList("SELECT * FROM charges");
    }

    private UUID user(String name, String phone, String role) {
        return db.queryForObject("INSERT INTO users (email, password_hash, full_name, phone_number, role, phone_verified_at, approved_at) "
                + "VALUES (?, 'x', ?, ?, ?, now(), now()) RETURNING id", UUID.class, name + "@example.com", name, phone, role);
    }
}
