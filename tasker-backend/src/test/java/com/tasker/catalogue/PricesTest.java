package com.tasker.catalogue;

import com.tasker.support.IntegrationTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockHttpServletResponse;

import static com.tasker.support.People.read;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** PRICE-01, PRICE-02, PROV-02, ADM-03: providers set prices, inside limits that an admin controls. */
class PricesTest extends IntegrationTest {

    private int cleaning, help, plumbing, oneBedroom;
    private String mary, amina, admin;

    @BeforeEach
    void maryCleansHomes() throws Exception {
        db.update("UPDATE users SET approved_at = NULL");
        cleaning = service("House cleaning");
        help = service("Cleaning help");
        plumbing = service("Plumbing");
        oneBedroom = db.queryForObject("SELECT id FROM service_sizes WHERE service_id = ? AND name = '1 bedroom'", Integer.class, cleaning);
        mary = people.verified("Mary", "0711000002", "PROVIDER");
        db.update("UPDATE users SET approved_at = now(), location = ST_SetSRID(ST_MakePoint(36.762, -1.3958), 4326)::geography");
        amina = people.verified("Amina", "0711000001", "CLIENT");
        admin = adminToken();
    }

    @AfterEach
    void putTheCatalogueBack() {
        db.update("UPDATE service_sizes SET min_kes = 1500, max_kes = 4200, active = true WHERE id = ?", oneBedroom);
        db.update("UPDATE services SET visible = name IN ('House cleaning', 'Cleaning help')");
        db.update("UPDATE settings SET value = starting_value");
    }

    @ParameterizedTest
    @CsvSource({"1499, 400", "1500, 204", "4200, 204", "4201, 400", "0, 400", "-5, 400"})
    void aPriceOutsideTheRangeIsRefusedAndTheRangeIsShown(int price, int expected) throws Exception {
        MockHttpServletResponse answer = setPrice(cleaning, oneBedroom, price);
        assertThat(answer.getStatus()).isEqualTo(expected);
        if (price > 0 && expected == 400) {
            assertThat(answer.getContentAsString()).contains("KES 1,500").contains("KES 4,200");
        }
    }

    @Test
    void aPriceMustFitTheKindOfService() throws Exception {
        assertThat(setPrice(cleaning, null, 2000).getStatus()).as("a size is needed").isEqualTo(400);
        assertThat(setPrice(help, oneBedroom, 300).getStatus()).as("hourly work has no size").isEqualTo(400);
        assertThat(setPrice(help, null, 300).getStatus()).isEqualTo(204);
        assertThat(setPrice(plumbing, null, 500).getStatus()).as("hidden").isEqualTo(400);
    }

    @Test
    void oneWrongPriceChangesNothing() throws Exception {
        setPrice(cleaning, oneBedroom, 2000);
        assertThat(people.call(HttpMethod.PUT, "me/prices", mary, """
                {"prices":[{"serviceId":%d,"priceKes":300},{"serviceId":%d,"sizeId":%d,"priceKes":9}]}"""
                .formatted(help, cleaning, oneBedroom)).getStatus()).isEqualTo(400);
        assertThat(db.queryForList("SELECT price_kes FROM provider_prices", Integer.class)).containsExactly(2000);
    }

    @Test
    void withoutAPriceAProviderIsNotListed() throws Exception {
        assertThat(nearby(cleaning)).isEqualTo("[]");
        setPrice(cleaning, oneBedroom, 2000);
        assertThat(nearby(cleaning)).contains("Mary");
        assertThat(nearby(help)).isEqualTo("[]");
    }

    @Test
    void narrowingTheRangeHidesPricesOutsideIt() throws Exception {
        setPrice(cleaning, oneBedroom, 2000);
        assertThat(patch("services/" + cleaning, """
                {"sizes":[{"id":%d,"name":"1 bedroom","minKes":2500,"maxKes":4200,"expectedHours":3,"active":true}],
                 "reason":"Prices checked with providers"}""".formatted(oneBedroom))).isEqualTo(204);
        assertThat(nearby(cleaning)).isEqualTo("[]");
        assertThat(people.get("me/prices", mary).getContentAsString()).as("Mary can see why").contains("2500");
        assertThat(db.queryForList("SELECT reason FROM admin_actions WHERE action = 'CHANGE_SERVICE' AND at = ?", String.class,
                java.sql.Timestamp.from(clock.instant()))).anyMatch(reason -> reason.contains("Prices checked"));
    }

    @Test
    void theListOfServicesShowsTodaysPricesButNoPeople() throws Exception {
        setPrice(cleaning, oneBedroom, 2000);
        MockHttpServletResponse list = people.get("services", null);
        assertThat(list.getContentAsString()).doesNotContain("Mary", "711000002", "Plumbing");
        assertThat(read(list, "$[0].pricingType")).isEqualTo("FIXED");
        assertThat(read(list, "$[0].fromKes")).isEqualTo("2000");
        assertThat(read(list, "$[1].fromKes")).as("nobody offers it, so no price is invented").isNull();
        assertThat(read(list, "$[0].sizes.length()")).isEqualTo("4");
    }

    @Test
    void anUnavailableProviderIsNotListed() throws Exception {
        setPrice(cleaning, oneBedroom, 2000);
        assertThat(people.call(HttpMethod.PUT, "me/availability", mary, "{\"isAvailable\":false}").getStatus()).isEqualTo(200);
        assertThat(nearby(cleaning)).isEqualTo("[]");
        assertThat(read(people.get("me", mary), "$.isAvailable")).isEqualTo("false");
        assertThat(people.call(HttpMethod.PUT, "me/availability", amina, "{\"isAvailable\":true}").getStatus()).isEqualTo(403);
    }

    @Test
    void anAreaWeDoNotServeIsRefusedInPlainWords() throws Exception {
        MockHttpServletResponse mombasa = people.post("jobs", amina, request(cleaning, -4.04, 39.66), "key");
        assertThat(mombasa.getStatus()).isEqualTo(409);
        assertThat(read(mombasa, "$.code")).isEqualTo("AREA_NOT_SERVED");
        assertThat(read(mombasa, "$.message")).contains("Ongata Rongai");
    }

    @Test
    void aServiceIsShownOnlyWhenItsSetUpIsComplete() throws Exception {
        int id = Integer.parseInt(read(people.post("admin/services", admin, """
                {"name":"Window cleaning %s","description":"Clean windows","iconName":"cleaning","pricingType":"FIXED","reason":"New idea"}"""
                .formatted(System.nanoTime())), "$.id"));
        assertThat(patch("services/" + id, "{\"visible\":true,\"reason\":\"Open it\"}")).as("no sizes yet").isEqualTo(400);
        assertThat(patch("services/" + cleaning, "{\"pricingType\":\"HOURLY\",\"reason\":\"Try hourly\"}")).as("while visible").isEqualTo(409);
        assertThat(patch("services/" + cleaning, "{\"visible\":false}")).as("no reason").isEqualTo(400);
        db.update("DELETE FROM services WHERE id = ?", id);
    }

    @ParameterizedTest
    @CsvSource({"payout_after_hours, 24, 204", "payout_after_hours, 23, 400", "payout_after_hours, 96, 204", "payout_after_hours, 97, 400",
            "commission_percent, 0, 204", "commission_percent, 20, 204", "commission_percent, 21, 400", "commission_percent, -1, 400",
            "no_such_setting, 5, 404"})
    void settingsOnlyMoveInsideSafeLimits(String key, int value, int expected) throws Exception {
        assertThat(people.call(HttpMethod.PATCH, "admin/settings", admin,
                "{\"key\":\"%s\",\"value\":%d,\"reason\":\"Trying it\"}".formatted(key, value)).getStatus()).isEqualTo(expected);
        if (expected == 204) {
            assertThat(db.queryForMap("SELECT new_value FROM setting_changes ORDER BY id DESC LIMIT 1")).containsEntry("new_value", value);
            assertThatThrownBy(() -> db.update("DELETE FROM setting_changes")).hasMessageContaining("cannot be changed");
        }
    }

    @ParameterizedTest
    @CsvSource({"GET, services", "POST, services", "PATCH, services/1", "GET, settings", "PATCH, settings", "GET, areas", "PUT, areas"})
    void onlyAdminsChangeTheCatalogue(HttpMethod method, String path) throws Exception {
        assertThat(people.call(method, "admin/" + path, mary, "{}").getStatus()).isEqualTo(403);
        assertThat(people.call(method, "admin/" + path, null, "{}").getStatus()).isEqualTo(401);
    }

    private int service(String name) {
        return db.queryForObject("SELECT id FROM services WHERE name = ?", Integer.class, name);
    }

    private MockHttpServletResponse setPrice(int service, Integer size, int price) throws Exception {
        return people.call(HttpMethod.PUT, "me/prices", mary, """
                {"prices":[{"serviceId":%d,"sizeId":%s,"priceKes":%d}]}""".formatted(service, size, price));
    }

    private int patch(String path, String body) throws Exception {
        return people.call(HttpMethod.PATCH, "admin/" + path, admin, body).getStatus();
    }

    /** Who a client can choose for this service. */
    private String nearby(int service) throws Exception {
        MockHttpServletResponse job = people.post("jobs", amina, request(service, -1.3958, 36.762), java.util.UUID.randomUUID().toString());
        return people.get("jobs/" + read(job, "$.id") + "/providers", amina).getContentAsString();
    }

    private String request(int service, double latitude, double longitude) {
        return """
                {"serviceId":%d,%s,"latitude":%s,"longitude":%s,"estate":"Olekasasi","landmark":"Blue gate","startsAt":"2027-01-06T07:00:00Z"}"""
                .formatted(service, service == help ? "\"hours\":2" : "\"sizeId\":" + oneBedroom, latitude, longitude);
    }
}
