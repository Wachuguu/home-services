package com.tasker;

import com.tasker.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** ACC-02 and SYS-03: errors have one shape and give nothing away, and times are standard UTC times. */
class ErrorsAndDatesTest extends IntegrationTest {

    @Test
    void wrongPasswordAndUnknownAccountLookTheSame() throws Exception {
        people.register("Amina", "0711000001", "CLIENT");

        String wrongPassword = login("0711000001", "not the password")
                .andExpect(status().isUnauthorized()).andReturn().getResponse().getContentAsString();
        String unknownAccount = login("0711000008", "not the password")
                .andExpect(status().isUnauthorized()).andReturn().getResponse().getContentAsString();

        assertThat(wrongPassword).isEqualTo(unknownAccount).contains("WRONG_LOGIN");
    }

    @Test
    void noLoginGives401InTheSameShape() throws Exception {
        mvc.perform(get("/api/v1/me")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("NOT_LOGGED_IN")).andExpect(jsonPath("$.message").isNotEmpty());
    }

    @Test
    void aClientGets403OnAdminPages() throws Exception {
        String client = people.verified("Amina", "0711000001", "CLIENT");
        mvc.perform(get("/api/v1/admin/stats").header("Authorization", "Bearer " + client))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("NOT_ALLOWED"));
    }

    @Test
    void invalidFieldsAreNamed() throws Exception {
        mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.fields.phoneNumber").isNotEmpty()).andExpect(jsonPath("$.fields.password").isNotEmpty());
    }

    @Test
    void unreadableRequestsAndUnknownIdsGiveNoTechnicalDetail() throws Exception {
        String client = people.verified("Amina", "0711000001", "CLIENT");
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content("{broken"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(content().string(not(containsString("Exception"))));
        UUID unknown = UUID.randomUUID();
        mvc.perform(get("/api/v1/jobs/" + unknown).header("Authorization", "Bearer " + client))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.message").value("We cannot find this job."));
        mvc.perform(get("/api/v1/jobs/not-an-id").header("Authorization", "Bearer " + client))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_INPUT"));
    }

    @Test
    void timesAreStandardUtcTimesFromOurClock() throws Exception {
        String client = people.verified("Amina", "0711000001", "CLIENT");
        Integer service = db.queryForObject("SELECT id FROM services WHERE name = 'House cleaning'", Integer.class);

        mvc.perform(post("/api/v1/jobs").header("Authorization", "Bearer " + client)
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"categoryId":%d,"title":"Clean","latitude":-1.39,"longitude":36.76,
                                 "scheduledAt":"2027-01-05T09:00:00+03:00"}""".formatted(service)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.scheduledAt").value("2027-01-05T06:00:00Z"))
                .andExpect(jsonPath("$.createdAt").value("2027-01-04T06:00:00Z"));
    }

    @Test
    void adminAnswersNeverContainPasswords() throws Exception {
        people.register("Dan", "0711000002", "PROVIDER");
        db.update("INSERT INTO provider_skills (provider_id, category_id) SELECT u.id, s.id FROM users u, services s "
                + "WHERE s.name = 'House cleaning'");
        String admin = adminToken();

        mvc.perform(get("/api/v1/admin/providers/unverified-skills").header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].providerName").value("Dan"))
                .andExpect(content().string(not(containsString("assword"))))
                .andExpect(content().string(not(containsString("$2a$"))));
    }

    private ResultActions login(String phone, String password) throws Exception {
        return mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"phoneNumber\":\"%s\",\"password\":\"%s\"}".formatted(phone, password)));
    }
}
