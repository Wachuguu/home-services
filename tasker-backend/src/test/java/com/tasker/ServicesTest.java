package com.tasker;

import com.jayway.jsonpath.JsonPath;
import com.tasker.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** A-19, A-26: people see the open services only, without an account. */
class ServicesTest extends IntegrationTest {

    @Test
    void onlyOpenServicesAreListed() throws Exception {
        String body = mvc.perform(get("/api/v1/services")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        List<String> names = JsonPath.read(body, "$[*].name");
        assertThat(names).containsExactlyInAnyOrder("House cleaning", "Cleaning help");
    }

    @Test
    void aHiddenServiceCannotBeOpenedOrBooked() throws Exception {
        Integer plumbing = db.queryForObject("SELECT id FROM services WHERE name = 'Plumbing'", Integer.class);

        mvc.perform(get("/api/v1/services/" + plumbing)).andExpect(status().isNotFound());

        String client = people.verified("Amina", "0711000001", "CLIENT");
        mvc.perform(post("/api/v1/jobs").header("Authorization", "Bearer " + client)
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"categoryId":%d,"title":"Fix a tap","latitude":-1.39,"longitude":36.76}""".formatted(plumbing)))
                .andExpect(status().isNotFound());
    }
}
