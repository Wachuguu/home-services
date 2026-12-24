package com.tasker.job;

import com.tasker.security.JwtTokenProvider;
import com.tasker.security.UserPrincipal;
import com.tasker.repository.UserRepository;
import com.tasker.support.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/** SYS-01: a job is private. Each row is an attack on someone else's job. */
class JobOwnershipTest extends IntegrationTest {

    @Autowired UserRepository users;
    @Autowired JwtTokenProvider tokens;

    private UUID owner, worker, strangerClient, strangerProvider, job;

    @BeforeEach
    void aminaHasAJobWithDan() {
        owner = user("Amina", "+254711000001", "CLIENT");
        worker = user("Dan", "+254711000002", "PROVIDER");
        strangerClient = user("Eve", "+254711000003", "CLIENT");
        strangerProvider = user("Sam", "+254711000004", "PROVIDER");
        job = job("MATCHED", worker);
        db.update("INSERT INTO payments (job_id, client_id, provider_id, amount) VALUES (?, ?, ?, 1500)", job, owner, worker);
    }

    @ParameterizedTest(name = "a stranger cannot {0} ({4}, job {3})")
    @CsvSource({
            "view,         GET,  /api/jobs/{id},          MATCHED,     client",
            "view,         GET,  /api/jobs/{id},          MATCHED,     provider",
            "match,        POST, /api/jobs/{id}/match,    REQUESTED,   client",
            "match,        POST, /api/jobs/{id}/match,    REQUESTED,   provider",
            "start,        PUT,  /api/jobs/{id}/start,    MATCHED,     client",
            "start,        PUT,  /api/jobs/{id}/start,    MATCHED,     provider",
            "complete,     PUT,  /api/jobs/{id}/complete, IN_PROGRESS, client",
            "complete,     PUT,  /api/jobs/{id}/complete, IN_PROGRESS, provider",
            "cancel,       PUT,  /api/jobs/{id}/cancel,   MATCHED,     client",
            "cancel,       PUT,  /api/jobs/{id}/cancel,   MATCHED,     provider",
            "pay for,      POST, /api/payments/initiate,  MATCHED,     client",
            "pay for,      POST, /api/payments/initiate,  MATCHED,     provider",
            "see money of, GET,  /api/payments/{id},      MATCHED,     client",
            "see money of, GET,  /api/payments/{id},      MATCHED,     provider"})
    void strangersAreBlocked(String attack, HttpMethod method, String path, String status, String role) throws Exception {
        db.update("UPDATE jobs SET status = ?, provider_id = ? WHERE id = ?",
                status, status.equals("REQUESTED") ? null : worker, job);
        UUID stranger = role.equals("client") ? strangerClient : strangerProvider;
        String before = jobRow();

        MockHttpServletResponse real = call(stranger, method, path, job);
        MockHttpServletResponse invented = call(stranger, method, path, UUID.randomUUID());

        assertThat(real.getStatus()).isEqualTo(404);
        assertThat(real.getContentAsString()).as("looks exactly like a job that does not exist")
                .isEqualTo(invented.getContentAsString()).doesNotContain("Amina", "Dan");
        assertThat(jobRow()).as("nothing changed").isEqualTo(before);
        assertThat(mpesa.requests()).as("no money was asked for").isEmpty();
    }

    @ParameterizedTest(name = "{0} gets {4} for {2}")
    @CsvSource({
            "owner,  PUT,  /api/jobs/{id}/start,    MATCHED,     403",
            "owner,  PUT,  /api/jobs/{id}/complete, IN_PROGRESS, 403",
            "worker, POST, /api/jobs/{id}/match,    REQUESTED,   404",
            "worker, PUT,  /api/jobs/{id}/cancel,   MATCHED,     403",
            "worker, POST, /api/payments/initiate,  MATCHED,     403",
            "worker, GET,  /api/payments/{id},      MATCHED,     403",
            "admin,  POST, /api/jobs/{id}/match,    REQUESTED,   403",
            "admin,  PUT,  /api/jobs/{id}/start,    MATCHED,     403",
            "admin,  PUT,  /api/jobs/{id}/complete, IN_PROGRESS, 403",
            "admin,  PUT,  /api/jobs/{id}/cancel,   MATCHED,     403",
            "admin,  POST, /api/payments/initiate,  MATCHED,     403",
            "admin,  GET,  /api/jobs/{id},          MATCHED,     200",
            "admin,  GET,  /api/payments/{id},      MATCHED,     200",
            "worker, GET,  /api/jobs/{id},          MATCHED,     200",
            "owner,  GET,  /api/jobs/{id},          MATCHED,     200",
            "owner,  GET,  /api/payments/{id},      MATCHED,     200",
            "worker, PUT,  /api/jobs/{id}/start,    MATCHED,     200",
            "worker, PUT,  /api/jobs/{id}/complete, IN_PROGRESS, 200",
            "owner,  POST, /api/jobs/{id}/match,    REQUESTED,   200",
            "owner,  PUT,  /api/jobs/{id}/cancel,   MATCHED,     200"})
    void eachRoleCanDoItsOwnPartOnly(String who, HttpMethod method, String path, String status, int expected) throws Exception {
        db.update("UPDATE jobs SET status = ?, provider_id = ? WHERE id = ?",
                status, status.equals("REQUESTED") ? null : worker, job);
        UUID user = switch (who) {
            case "owner" -> owner;
            case "worker" -> worker;
            default -> user("Boss", "+254711000009", "ADMIN");
        };
        String before = jobRow();

        assertThat(call(user, method, path, job).getStatus()).isEqualTo(expected);

        if (expected != 200) {
            assertThat(jobRow()).isEqualTo(before);
        }
    }

    @Test
    void theListShowsOnlyMyOwnJobs() throws Exception {
        assertThat(call(owner, HttpMethod.GET, "/api/jobs/my-jobs", job).getContentAsString()).contains(job.toString());
        assertThat(call(worker, HttpMethod.GET, "/api/jobs/my-jobs", job).getContentAsString()).contains(job.toString());
        assertThat(call(strangerClient, HttpMethod.GET, "/api/jobs/my-jobs", job).getContentAsString()).isEqualTo("[]");
        assertThat(call(strangerProvider, HttpMethod.GET, "/api/jobs/my-jobs", job).getContentAsString()).isEqualTo("[]");
    }

    @Test
    void aClientCannotPutAnotherClientOnTheJob() throws Exception {
        db.update("UPDATE jobs SET status = 'REQUESTED', provider_id = NULL WHERE id = ?", job);
        worker = strangerClient; // the body names a client, not a provider
        assertThat(call(owner, HttpMethod.POST, "/api/jobs/{id}/match", job).getStatus()).isEqualTo(404);
    }

    private MockHttpServletResponse call(UUID user, HttpMethod method, String path, UUID id) throws Exception {
        MockHttpServletRequestBuilder call = path.contains("{id}") ? request(method, path, id) : request(method, path);
        call.header("Authorization", "Bearer " + tokens.generateToken(UserPrincipal.fromUser(users.findById(user).orElseThrow())));
        if (method == HttpMethod.POST) {
            call.contentType(MediaType.APPLICATION_JSON).content("""
                    {"jobId":"%s","providerId":"%s","phoneNumber":"254711000003","amount":1}""".formatted(id, worker));
        }
        return mvc.perform(call).andReturn().getResponse();
    }

    private String jobRow() {
        return db.queryForMap("SELECT * FROM jobs WHERE id = ?", job).toString();
    }

    private UUID user(String name, String phone, String role) {
        return db.queryForObject("INSERT INTO users (email, password_hash, full_name, phone_number, role) "
                + "VALUES (?, 'x', ?, ?, ?) RETURNING id", UUID.class, name + "@example.com", name, phone, role);
    }

    private UUID job(String status, UUID provider) {
        return db.queryForObject("INSERT INTO jobs (client_id, provider_id, category_id, title, status) "
                + "VALUES (?, ?, (SELECT id FROM services WHERE name = 'House cleaning'), 'Clean', ?) RETURNING id",
                UUID.class, owner, provider, status);
    }
}
