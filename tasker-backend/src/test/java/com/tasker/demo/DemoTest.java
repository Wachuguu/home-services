package com.tasker.demo;

import com.jayway.jsonpath.JsonPath;
import com.tasker.support.TestDatabase;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

/** The whole demo over HTTP, with its pretend people, pretend M-Pesa and pretend SMS, only faster. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT, properties = {
        "app.jwt.secret=only-for-automated-tests-never-used-anywhere-else", "app.data-key=only-for-automated-tests-never-used-anywhere-else",
        "app.demo.seconds=1", "app.pretend-mpesa-seconds=1", "app.demo.clean-at=-"})
@ActiveProfiles("demo")
@Import(DemoTest.Database.class)
class DemoTest {

    @TestConfiguration(proxyBeanMethods = false)
    static class Database {
        @Bean
        @ServiceConnection
        PostgreSQLContainer postgres() { return TestDatabase.create(); }
    }

    @TempDir static Path website;
    static int port;

    @BeforeAll
    static void aWebsite() throws Exception {
        Files.writeString(website.resolve("index.html"), "<title>Zeidi demo</title>");
    }

    @DynamicPropertySource
    static void settings(DynamicPropertyRegistry settings) throws Exception {
        try (ServerSocket free = new ServerSocket(0)) { port = free.getLocalPort(); }
        settings.add("server.port", () -> port);
        settings.add("DEMO_WEBSITE", () -> website.toUri());
    }

    @Autowired JdbcTemplate db;
    private final HttpClient http = HttpClient.newHttpClient();

    private HttpResponse<String> send(String method, String path, String token, String body, String... headers) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        if (token != null) request.header("Authorization", "Bearer " + token);
        if (headers.length == 0) request.header("Content-Type", "application/json"); else request.headers(headers);
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private String ok(String method, String path, String token, String body, String... headers) throws Exception {
        HttpResponse<String> answer = send(method, "/api/v1/" + path, token, body, headers);
        assertThat(answer.statusCode()).as(method + " " + path + " " + answer.body()).isBetween(200, 299);
        return answer.body();
    }

    private static <T> T read(String json, String path) { return JsonPath.read(json, path); }

    private String visitor(String as) throws Exception {
        return read(ok("POST", "demo/start", null, "{\"as\":\"" + as + "\"}"), "$.accessToken");
    }

    private String wait(String token, String job, String status) throws Exception {
        String view = "";
        for (int i = 0; i < 60; i++) {
            view = ok("GET", "jobs/" + job, token, null);
            if (status.equals(read(view, "$.status"))) return view;
            Thread.sleep(500);
        }
        return fail("Never became " + status + ": " + view);
    }

    private String sms(String token, String pattern) throws Exception {
        for (int i = 0; i < 60; i++) {
            for (String text : JsonPath.<List<String>>read(ok("GET", "demo/messages", token, null), "$[*].text")) {
                Matcher found = Pattern.compile(pattern).matcher(text);
                if (found.find()) return found.group(1);
            }
            Thread.sleep(500);
        }
        return fail("No SMS with " + pattern);
    }

    /** A client with a confirmed number and a job that is not given to anyone yet. */
    private String[] clientWithRequest() throws Exception {
        String client = visitor("CLIENT");
        ok("POST", "me/phone/code", client, null);
        ok("POST", "me/phone/verify", client, "{\"code\":\"" + sms(client, "\\b(\\d{6})\\b") + "\"}");
        String service = ok("GET", "services", null, null);
        int id = JsonPath.<List<Integer>>read(service, "$[?(@.name=='House cleaning')].id").getFirst();
        String details = ok("GET", "services/" + id, null, null);
        int size = read(details, "$.sizes[1].id");
        List<Integer> questions = read(details, "$.questions[*].id");
        String answers = String.join(",", questions.stream().map(q -> {
            List<String> choices = JsonPath.<List<List<String>>>read(details, "$.questions[?(@.id==" + q + ")].choices").getFirst();
            return "{\"questionId\":" + q + ",\"answer\":\"" + (choices.isEmpty() ? "Yes" : choices.getFirst()) + "\"}";
        }).toList());
        String job = read(ok("POST", "jobs", client, """
                {"serviceId":%d,"sizeId":%d,"latitude":-1.3958,"longitude":36.762,"estate":"Olekasasi","landmark":"Blue gate","startsAt":"%s","answers":[%s]}"""
                .formatted(id, size, Instant.now().plus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS), answers),
                "Content-Type", "application/json", "Idempotency-Key", UUID.randomUUID().toString()), "$.id");
        return new String[]{client, job};
    }

    private void choose(String client, String job) throws Exception {
        String workers = ok("GET", "jobs/" + job + "/providers", client, null);
        ok("POST", "jobs/" + job + "/invitations", client, "{\"providerId\":\"%s\",\"shownPrice\":%d}"
                .formatted(JsonPath.<String>read(workers, "$[0].providerId"), JsonPath.<Integer>read(workers, "$[0].priceKes")));
    }

    @Test
    void oneVisitorFinishesAWholeJobAsAClient() throws Exception {
        String[] both = clientWithRequest();
        String client = both[0], job = both[1];
        choose(client, job);
        wait(client, job, "ACCEPTED");
        String charge = read(ok("GET", "jobs/" + job + "/payments", client, null), "$.chargeId");
        ok("POST", "jobs/" + job + "/payments", client, "{\"chargeId\":\"" + charge + "\",\"phoneNumber\":\"0199123410\"}",
                "Content-Type", "application/json", "Idempotency-Key", "k1");
        wait(client, job, "IN_PROGRESS"); // the pretend worker came with the right code
        wait(client, job, "AWAITING_CONFIRMATION");
        ok("POST", "jobs/" + job + "/confirm", client, null);
        wait(client, job, "COMPLETED");
    }

    @Test
    void oneVisitorFinishesAWholeJobAsAWorkerAndIsPaid() throws Exception {
        String worker = visitor("WORKER");
        String job = null;
        for (int i = 0; i < 100 && job == null; i++) {
            List<String> asked = read(ok("GET", "me/requests", worker, null), "$[*].id");
            if (asked.isEmpty()) Thread.sleep(500); else job = asked.getFirst();
        }
        ok("POST", "jobs/" + job + "/accept", worker, null);
        wait(worker, job, "BOOKED");
        String here = "{\"latitude\":-1.3958,\"longitude\":36.762,\"accuracyM\":10}";
        ok("POST", "jobs/" + job + "/set-off", worker, "{\"location\":" + here + "}");
        ok("POST", "jobs/" + job + "/arrive", worker, "{\"code\":\"" + sms(worker, "start code is (\\d+)") + "\",\"location\":" + here + "}");
        ok("POST", "jobs/" + job + "/finish", worker, null);
        wait(worker, job, "COMPLETED");
        for (int i = 0; i < 60; i++) {
            if (JsonPath.<Integer>read(ok("GET", "me/earnings", worker, null), "$.sentThisMonthKes") > 0) return;
            Thread.sleep(500);
        }
        fail("Never paid");
    }

    @Test
    void nobodySeesAnotherVisitor() throws Exception {
        String worker = visitor("WORKER");
        String workerId = read(ok("GET", "me", worker, null), "$.id");
        String[] both = clientWithRequest();
        assertThat(JsonPath.<List<String>>read(ok("GET", "jobs/" + both[1] + "/providers", both[0], null), "$[*].providerId")).hasSize(4).doesNotContain(workerId);
        choose(both[0], both[1]);
        for (String other : List.of(visitor("CLIENT"), worker)) {
            for (String path : List.of("", "/contact", "/providers", "/payments", "/refunds", "/code")) {
                assertThat(send("GET", "/api/v1/jobs/" + both[1] + path, other, null).statusCode()).as(path).isEqualTo(404);
            }
            for (String step : List.of("accept", "confirm", "cancel", "finish")) {
                assertThat(send("POST", "/api/v1/jobs/" + both[1] + "/" + step, other, "{}").statusCode()).as(step).isEqualTo(404);
            }
            assertThat(send("POST", "/api/v1/jobs/" + both[1] + "/payments", other, "{\"chargeId\":\"" + UUID.randomUUID() + "\",\"phoneNumber\":\"0199123410\"}",
                    "Content-Type", "application/json", "Idempotency-Key", "x").statusCode()).isEqualTo(404);
            assertThat(JsonPath.<List<?>>read(ok("GET", "jobs", other, null), "$[?(@.id=='" + both[1] + "')]")).isEmpty();
        }
        assertThat(send("GET", "/api/v1/demo/messages", null, null).statusCode()).isEqualTo(401);
        String[] fresh = {visitor("CLIENT"), visitor("CLIENT")};
        ok("POST", "me/phone/code", fresh[0], null);
        sms(fresh[0], "\\b(\\d{6})\\b");
        assertThat(ok("GET", "demo/messages", fresh[1], null)).isEqualTo("[]");
    }

    @ParameterizedTest
    @ValueSource(strings = {"POST auth/register", "POST auth/login", "POST auth/login/code", "POST auth/password-reset", "POST auth/password-reset/confirm",
            "GET admin/queue", "GET admin/payments", "POST admin/areas", "GET me/application", "POST me/application/files", "PUT me/payout-number", "POST me/payout-number/lost"})
    void whatDoesNotBelongInADemoIsClosed(String address) throws Exception {
        String[] parts = address.split(" ");
        for (String token : new String[]{visitor("CLIENT"), visitor("WORKER")}) {
            assertThat(send(parts[0], "/api/v1/" + parts[1], token, "{}").statusCode()).isEqualTo(403);
        }
        assertThat(send(parts[0], "/api/v1/" + parts[1], null, "{}").statusCode()).isIn(401, 403);
    }

    @Test
    void closedAddressesCannotBeReachedByWritingThemDifferently() throws Exception {
        String client = visitor("CLIENT");
        for (String path : List.of("/api/v1/admin;x=1/queue", "/api/v1//admin/queue", "/api/v1/./admin/queue", "/api/v1/jobs/../admin/queue", "/api/v1/%61dmin/queue", "/API/v1/admin/queue",
                "/api/v1/auth/login/", "/api/v1/%61uth/login", "/api/v1/auth;a/login")) {
            assertThat(send("GET", path, client, null).statusCode()).as(path).isIn(400, 401, 403, 404);
            assertThat(send("POST", path, null, "{\"phoneNumber\":\"0199000001\",\"password\":\"password123\"}").statusCode()).as(path).isIn(400, 401, 403, 404, 405);
        }
    }

    @Test
    void nobodyHasAPasswordAndThereIsNoAdmin() {
        assertThat(db.queryForObject("SELECT count(*) FROM users WHERE password_hash <> '!' OR role = 'ADMIN'", Integer.class)).isZero();
        assertThat(db.queryForObject("SELECT count(*) FROM users WHERE phone_number NOT LIKE '+254199%'", Integer.class)).isZero();
    }

    @Test
    void aMadeUpPaymentMessageDoesNothing() throws Exception {
        assertThat(send("POST", "/api/v1/hooks/mpesa/stk/" + UUID.randomUUID(), null,
                "{\"Body\":{\"stkCallback\":{\"ResultCode\":0}}}").statusCode()).isEqualTo(404);
    }

    @Test
    void aPhotoIsNeverKept() throws Exception {
        String[] both = clientWithRequest();
        String form = "--b\r\nContent-Disposition: form-data; name=\"file\"; filename=\"me.jpg\"\r\nContent-Type: image/jpeg\r\n\r\nMY PRIVATE FACE\r\n--b--\r\n";
        String photo = read(ok("POST", "jobs/" + both[1] + "/photos", both[0], form, "Content-Type", "multipart/form-data; boundary=b"), "$.id");
        assertThat(ok("GET", "jobs/" + both[1] + "/photos/" + photo, both[0], null)).doesNotContain("PRIVATE").isNotEmpty();
    }

    @Test
    void theWebsiteComesFromTheSameAddressAndStaysOutOfSearch() throws Exception {
        HttpResponse<String> page = send("GET", "/", null, null);
        assertThat(page.body()).contains("Zeidi demo");
        for (HttpResponse<String> answer : List.of(page, send("GET", "/api/v1/services", null, null), send("GET", "/nothing-here", null, null))) {
            assertThat(answer.headers().firstValue("X-Robots-Tag")).hasValueSatisfying(value -> assertThat(value).contains("noindex"));
        }
        assertThat(send("GET", "/actuator/env", null, null).statusCode()).isIn(401, 403, 404);
        assertThat(send("GET", "/../application-demo.yml", null, null).statusCode()).isIn(400, 404);
    }

    @Test
    void theWebsiteKeepsItsLoginInACookieThatScriptsCannotRead() throws Exception {
        HttpResponse<String> start = send("POST", "/api/v1/demo/start", null, "{\"as\":\"CLIENT\"}", "Content-Type", "application/json", "X-Client", "web");
        assertThat(start.headers().firstValue("Set-Cookie").orElseThrow()).contains("HttpOnly", "Secure", "SameSite=Strict");
        assertThat(start.body()).doesNotContain("refreshToken");
    }
}
