package com.tasker;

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
import org.testcontainers.utility.DockerImageName;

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
    static PostgreSQLContainer postgres = new PostgreSQLContainer(
            DockerImageName.parse("postgis/postgis:16-3.4").asCompatibleSubstituteFor("postgres"));

    @Autowired MockMvc mvc;

    @Test
    void everyLoginInTheReadmeWorks() throws Exception {
        String readme = Files.readString(Path.of("../README.md"));
        List<String> emails = Pattern.compile("[a-z0-9]+@test\\.com").matcher(readme).results()
                .map(match -> match.group()).distinct().toList();
        assertThat(emails).hasSizeGreaterThanOrEqualTo(4);

        for (String email : emails) {
            int status = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"email\":\"%s\",\"password\":\"password123\"}".formatted(email)))
                    .andReturn().getResponse().getStatus();
            assertThat(status).as("login of %s", email).isEqualTo(200);
        }
    }
}
