package com.tasker.visit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletResponse;

import static com.tasker.support.People.read;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/** VISIT-05: the client buys the parts. The list never costs anything in the app. */
class ShoppingListTest extends VisitTestBase {

    private static final String TWO = "{\"items\":[{\"name\":\"Tap washer\",\"quantity\":\"2\"},{\"name\":\"PVC pipe\",\"quantity\":\"3 metres\"}]}";

    private MockHttpServletResponse write(String token, String body) throws Exception {
        return mvc.perform(put("/api/v1/jobs/" + job + "/shopping-list").header("Authorization", "Bearer " + token)
                .contentType("application/json").content(body)).andReturn().getResponse();
    }

    private MockHttpServletResponse tick(String token, String item, boolean bought) throws Exception {
        return mvc.perform(patch("/api/v1/jobs/" + job + "/shopping-list/" + item).header("Authorization", "Bearer " + token)
                .contentType("application/json").content("{\"bought\":" + bought + "}")).andReturn().getResponse();
    }

    @Test
    void maryWritesAndAminaTicks() throws Exception {
        MockHttpServletResponse saved = write(mary, TWO);
        assertThat(saved.getStatus()).isEqualTo(200);
        assertThat(saved.getContentAsString()).contains("Pay the shop directly. Cash you give the provider for materials is not protected.")
                .doesNotContainIgnoringCase("kes").doesNotContainIgnoringCase("total");
        String washer = read(people.get("jobs/" + job + "/shopping-list", amina), "$.items[0].id");
        assertThat(tick(mary, washer, true).getStatus()).isEqualTo(403);
        assertThat(tick(amina, washer, true).getStatus()).isEqualTo(200);
        assertThat(tick(amina, "7f000001-0000-4000-8000-000000000000", true).getStatus()).isEqualTo(404);
        assertThat(read(people.get("jobs/" + job + "/shopping-list", mary), "$.items[0].bought")).isEqualTo("true");

        write(mary, "{\"items\":[{\"name\":\"Tap washer\",\"quantity\":\"2\"},{\"name\":\"Glue\",\"quantity\":\"1 tube\"}]}");
        MockHttpServletResponse changed = people.get("jobs/" + job + "/shopping-list", amina);
        assertThat(read(changed, "$.items.length()")).isEqualTo("2");
        assertThat(read(changed, "$.items[0].bought")).as("what Amina has stays ticked").isEqualTo("true");
        assertThat(read(changed, "$.items[1].bought")).isEqualTo("false");
        assertThat(db.queryForObject("SELECT count(*) FROM charges WHERE job_id = ?", Integer.class, job)).as("no new charge").isEqualTo(1);
    }

    @Test
    void onlyFromPaymentOnwardsAndOnlyForThisJob() throws Exception {
        assertThat(write(amina, TWO).getStatus()).isEqualTo(403);
        assertThat(write(admin, TWO).getStatus()).isEqualTo(403);
        assertThat(write(people.verified("Eve", "0711000007", "PROVIDER"), TWO).getStatus()).isEqualTo(404);
        job = testJob("ACCEPTED", aminaId, maryId);
        assertThat(write(mary, TWO).getStatus()).isEqualTo(409);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"items\":[{\"name\":\"\",\"quantity\":\"1\"}]}", "{\"items\":[{\"name\":\"Tap\",\"quantity\":\"\"}]}", "{\"items\":[null]}"})
    void anEmptyLineIsRefused(String body) throws Exception {
        assertThat(write(mary, body).getStatus()).isEqualTo(400);
    }
}
