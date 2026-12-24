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
        String body = mvc.perform(get("/api/categories")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        List<String> names = JsonPath.read(body, "$[*].name");
        assertThat(names).containsExactlyInAnyOrder("House cleaning", "Cleaning help");
    }

    @Test
    void aHiddenServiceCannotBeOpenedOrBooked() throws Exception {
        Integer plumbing = db.queryForObject("SELECT id FROM services WHERE name = 'Plumbing'", Integer.class);

        mvc.perform(get("/api/categories/" + plumbing)).andExpect(status().isNotFound());

        String login = mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content("""
                {"email":"amina@example.com","password":"long enough password","fullName":"Amina",
                 "phoneNumber":"0711000001","role":"CLIENT"}""")).andReturn().getResponse().getContentAsString();
        mvc.perform(post("/api/jobs").header("Authorization", "Bearer " + JsonPath.read(login, "$.token"))
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"categoryId":%d,"title":"Fix a tap","latitude":-1.39,"longitude":36.76}""".formatted(plumbing)))
                .andExpect(status().isNotFound());
    }
}
