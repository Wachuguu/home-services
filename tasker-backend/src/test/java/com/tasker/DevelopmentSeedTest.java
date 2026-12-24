package com.tasker;

import com.tasker.support.TestDatabase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** SYS-07: every login printed in the README works on a fresh development database. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
@Testcontainers
class DevelopmentSeedTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = TestDatabase.create();

    /** An admin also needs an authenticator app, so the password gives "code needed". */
    static final String ADMIN = "0700000000";

    @Autowired MockMvc mvc;

    @Test
    void everyLoginInTheReadmeWorks() throws Exception {
        String readme = Files.readString(Path.of("../README.md"));
        List<String> phones = Pattern.compile("07\\d{8}").matcher(readme).results()
                .map(match -> match.group()).distinct().toList();
        assertThat(phones).hasSizeGreaterThanOrEqualTo(4);

        for (String phone : phones) {
            int status = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"phoneNumber\":\"%s\",\"password\":\"password123\"}".formatted(phone)))
                    .andReturn().getResponse().getStatus();
            assertThat(status).as("login of %s", phone).isEqualTo(phone.equals(ADMIN) ? 202 : 200);
        }
    }
}
