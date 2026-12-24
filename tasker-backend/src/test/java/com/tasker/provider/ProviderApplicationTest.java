package com.tasker.provider;

import com.tasker.account.Housekeeping;
import com.tasker.support.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;

import java.time.Duration;
import java.util.UUID;

import static com.tasker.support.People.read;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;

/** PROV-01, ADM-02, ADM-05: nobody enters a home before an admin has checked them. */
class ProviderApplicationTest extends IntegrationTest {

    static final byte[] PHOTO = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 1, 2, 3, 4, 5, 6, 7, 8, 9};
    static final String CHECKED = "{\"idChecked\":true,\"refereesCalled\":true,\"reason\":\"All checks done\"}";
    static final String REASON = "{\"reason\":\"The ID photo is not readable\"}";

    @Autowired Housekeeping housekeeping;

    private String dan, admin;
    private UUID danId, adminId;
    private int cleaning, bedsitter;

    @BeforeEach
    void danWantsToWork() throws Exception {
        cleaning = db.queryForObject("SELECT id FROM services WHERE name = 'House cleaning'", Integer.class);
        bedsitter = db.queryForObject("SELECT id FROM service_sizes WHERE service_id = ? AND name = 'Bedsitter'", Integer.class, cleaning);
        dan = people.verified("Dan", "0711000002", "PROVIDER");
        danId = db.queryForObject("SELECT id FROM users", UUID.class);
        db.update("UPDATE users SET location = ST_SetSRID(ST_MakePoint(36.76, -1.39), 4326)::geography");
        admin = adminToken();
        adminId = db.queryForObject("SELECT id FROM users WHERE role = 'ADMIN'", UUID.class);
    }

    @Test
    void aProviderIsListedAndChosenOnlyWhileApproved() throws Exception {
        String amina = people.verified("Amina", "0711000001", "CLIENT");
        assertThat(status()).isEqualTo("NONE");
        assertHidden(amina);

        apply();
        assertThat(status()).isEqualTo("PENDING");
        assertHidden(amina);

        assertThat(read(people.get("me", dan), "$.approved")).isEqualTo("false");
        assertThat(decide("approve", CHECKED)).isEqualTo(204);
        assertThat(read(people.get("me", dan), "$.approved")).isEqualTo("true");
        assertThat(status()).isEqualTo("APPROVED");
        assertThat(nearby(amina)).contains("Dan").doesNotContain("711000002");
        assertThat(choose(amina)).isEqualTo(200);

        assertThat(decide("suspend", REASON)).isEqualTo(204);
        assertThat(people.get("me", dan).getStatus()).as("logged out at once").isEqualTo(401);
        assertHidden(amina);

        assertThat(decide("unsuspend", REASON)).isEqualTo(204);
        assertThat(nearby(amina)).contains("Dan");
    }

    @Test
    void aRejectedProviderSeesWhyAndCanTryAgain() throws Exception {
        apply();
        assertThat(decide("reject", REASON)).isEqualTo(204);
        MockHttpServletResponse mine = people.get("me/application", dan);
        assertThat(read(mine, "$.status")).isEqualTo("REJECTED");
        assertThat(read(mine, "$.reason")).isEqualTo("The ID photo is not readable");
        assertThat(decide("approve", CHECKED)).as("already decided").isEqualTo(409);

        apply();
        assertThat(status()).isEqualTo("PENDING");
    }

    @ParameterizedTest
    @ValueSource(strings = {"ID_FRONT", "ID_BACK", "SELFIE"})
    void everyPhotoIsNeeded(String missing) throws Exception {
        for (String kind : new String[]{"ID_FRONT", "ID_BACK", "SELFIE"}) {
            if (!kind.equals(missing)) upload(dan, kind, PHOTO);
        }
        assertThat(submit(application("0711000005", "0711000006", cleaning, 1500))).isEqualTo(400);
    }

    @ParameterizedTest
    @CsvSource({"0711000005, 0711 000 005, 1500", "0711000002, 0711000006, 1500", "12, 0711000006, 1500",
            "0711000005, 0711000006, 0"})
    void twoOtherPeopleAndARealPriceAreNeeded(String first, String second, int price) throws Exception {
        uploadAll();
        assertThat(submit(application(first, second, cleaning, price))).isEqualTo(400);
    }

    @Test
    void aHiddenServiceCannotBeOffered() throws Exception {
        uploadAll();
        int plumbing = db.queryForObject("SELECT id FROM services WHERE name = 'Plumbing'", Integer.class);
        assertThat(submit(application("0711000005", "0711000006", plumbing, 1500))).isEqualTo(400);
    }

    @Test
    void approvalNeedsEveryCheck() throws Exception {
        apply();
        assertThat(decide("approve", "{\"idChecked\":false,\"refereesCalled\":true,\"reason\":\"ok then\"}")).isEqualTo(400);
        assertThat(decide("approve", "{\"idChecked\":true,\"refereesCalled\":false,\"reason\":\"ok then\"}")).isEqualTo(400);
        assertThat(decide("approve", "{\"idChecked\":true,\"refereesCalled\":true,\"reason\":\" \"}")).isEqualTo(400);
        assertThat(decide("suspend", "{}")).isEqualTo(400);
        db.update("UPDATE users SET phone_verified_at = NULL WHERE id = ?", danId);
        assertThat(decide("approve", CHECKED)).isEqualTo(409);
        assertThat(status()).isEqualTo("PENDING");
    }

    @Test
    void onlyPhotosAreAccepted() throws Exception {
        assertThat(upload(dan, "SELFIE", "<html><script>".getBytes()).getStatus()).isEqualTo(400);
        assertThat(upload(dan, "SELFIE", new byte[0]).getStatus()).isEqualTo(400);
        assertThat(upload(dan, "PASSPORT", PHOTO).getStatus()).isEqualTo(400);
    }

    @Test
    void photosCannotBeSwappedWhileAnAdminIsChecking() throws Exception {
        apply();
        assertThat(upload(dan, "ID_FRONT", PHOTO).getStatus()).isEqualTo(409);
        assertThat(submit(application("0711000005", "0711000006", cleaning, 1))).isEqualTo(409);
    }

    @Test
    void idPhotosAreEncryptedAndEachViewIsRecorded() throws Exception {
        apply();
        byte[] stored = db.queryForObject("SELECT content FROM application_files WHERE kind = 'ID_FRONT'", byte[].class);
        assertThat(stored).isNotEqualTo(PHOTO).hasSizeGreaterThan(PHOTO.length);

        MockHttpServletResponse seen = people.get("admin/providers/" + danId + "/files/ID_FRONT", admin);
        assertThat(seen.getContentAsByteArray()).isEqualTo(PHOTO);
        assertThat(seen.getHeader("Cache-Control")).contains("no-store");
        assertThat(db.queryForObject("SELECT count(*) FROM admin_actions WHERE admin_id = ? AND action = 'VIEW_FILE' AND target_id = ?",
                Integer.class, adminId, danId)).isEqualTo(1);
    }

    @Test
    void idPhotosAreDeletedSevenDaysAfterTheDecision() throws Exception {
        apply();
        clock.advance(Duration.ofDays(30));
        housekeeping.clean();
        assertThat(files()).as("still waiting").isEqualTo(3);
        admin = tokenOf(adminId);
        decide("approve", CHECKED);
        clock.advance(Duration.ofDays(6));
        housekeeping.clean();
        assertThat(files()).isEqualTo(3);
        clock.advance(Duration.ofDays(1).plusSeconds(1));
        housekeeping.clean();
        assertThat(files()).isZero();
    }

    @ParameterizedTest
    @CsvSource({"GET, providers", "GET, providers/{id}", "GET, providers/{id}/files/ID_FRONT", "POST, providers/{id}/approve",
            "POST, providers/{id}/reject", "POST, providers/{id}/suspend", "POST, providers/{id}/unsuspend", "GET, stats"})
    void onlyAdminsReachAdminPages(HttpMethod method, String path) throws Exception {
        apply();
        String amina = people.verified("Amina", "0711000001", "CLIENT");
        String url = "admin/" + path.replace("{id}", danId.toString());
        String body = method == HttpMethod.POST ? CHECKED : null;
        assertThat(people.call(method, url, amina, body).getStatus()).isEqualTo(403);
        assertThat(people.call(method, url, dan, body).getStatus()).isEqualTo(403);
        assertThat(people.call(method, url, null, body).getStatus()).isEqualTo(401);
        assertThat(status()).isEqualTo("PENDING");
    }

    @Test
    void aClientCannotApplyAndAnAdminCannotBeSuspended() throws Exception {
        String amina = people.verified("Amina", "0711000001", "CLIENT");
        assertThat(upload(amina, "SELFIE", PHOTO).getStatus()).isEqualTo(403);
        assertThat(people.get("me/application", amina).getStatus()).isEqualTo(403);
        assertThat(people.post("admin/providers/" + adminId + "/suspend", admin, REASON).getStatus()).isEqualTo(404);
    }

    @Test
    void adminRecordsCannotBeChanged() throws Exception {
        apply();
        decide("approve", CHECKED);
        assertThat(db.queryForMap("SELECT action, reason FROM admin_actions WHERE admin_id = ?", adminId))
                .containsEntry("action", "APPROVE_PROVIDER").containsEntry("reason", "All checks done");
        assertThatThrownBy(() -> db.update("UPDATE admin_actions SET reason = 'x'")).hasMessageContaining("cannot be changed");
        assertThatThrownBy(() -> db.update("DELETE FROM admin_actions")).hasMessageContaining("cannot be changed");
        assertThatThrownBy(() -> db.execute("TRUNCATE admin_actions")).hasMessageContaining("cannot be changed");
    }

    // ---- steps

    private void apply() throws Exception {
        uploadAll();
        assertThat(submit(application("0711000005", "0711000006", cleaning, 1500))).isEqualTo(201);
    }

    private void uploadAll() throws Exception {
        for (String kind : new String[]{"ID_FRONT", "ID_BACK", "SELFIE"}) {
            assertThat(upload(dan, kind, PHOTO).getStatus()).isEqualTo(204);
        }
    }

    private MockHttpServletResponse upload(String token, String kind, byte[] content) throws Exception {
        return mvc.perform(multipart("/api/v1/me/application/files").file(new MockMultipartFile("file", "x.jpg", "image/jpeg", content))
                .param("kind", kind).header("Authorization", "Bearer " + token)).andReturn().getResponse();
    }

    private String application(String referee1, String referee2, int service, int price) {
        return """
                {"services":[{"serviceId":%d,"sizeId":%d,"priceKes":%d}],
                 "referees":[{"name":"Ref One","phoneNumber":"%s"},{"name":"Ref Two","phoneNumber":"%s"}]}"""
                .formatted(service, bedsitter, price, referee1, referee2);
    }

    private int submit(String body) throws Exception {
        return people.post("me/application", dan, body).getStatus();
    }

    private String status() throws Exception {
        return read(people.get("me/application", dan), "$.status");
    }

    private int decide(String action, String body) throws Exception {
        return people.post("admin/providers/" + danId + "/" + action, admin, body).getStatus();
    }

    /** Who this client can choose for a bedsitter. */
    private String nearby(String client) throws Exception {
        return people.get("jobs/" + newJob(client) + "/providers", client).getContentAsString();
    }

    private int choose(String client) throws Exception {
        return people.post("jobs/" + newJob(client) + "/invitations", client,
                "{\"providerId\":\"" + danId + "\",\"shownPrice\":" + price() + "}").getStatus();
    }

    private String newJob(String client) throws Exception {
        return read(people.post("jobs", client, com.tasker.support.People.cleaningRequest(cleaning, bedsitter), UUID.randomUUID().toString()), "$.id");
    }

    private int price() {
        return db.queryForList("SELECT price_kes FROM provider_prices WHERE size_id = ?", Integer.class, bedsitter).stream().findFirst().orElse(1);
    }

    private void assertHidden(String client) throws Exception {
        assertThat(nearby(client)).isEqualTo("[]");
        assertThat(choose(client)).as("by direct request").isEqualTo(409);
    }

    private int files() {
        return db.queryForObject("SELECT count(*) FROM application_files", Integer.class);
    }
}
