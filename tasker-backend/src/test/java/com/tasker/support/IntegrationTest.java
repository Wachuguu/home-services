package com.tasker.support;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * The whole server, on a real PostgreSQL, with a clock the test controls and no real M-Pesa or SMS.
 * All tests share one database container. Accounts, jobs and money are emptied before each test.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(IntegrationTest.Fakes.class)
public abstract class IntegrationTest {

    @Autowired protected MockMvc mvc;
    @Autowired protected JdbcTemplate db;
    @Autowired protected TestClock clock;
    @Autowired protected FakePaymentGateway mpesa;
    @Autowired protected FakeSmsSender sms;

    @BeforeEach
    void startClean() {
        db.execute("TRUNCATE users CASCADE");
        clock.reset();
        mpesa.reset();
        sms.reset();
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Fakes {

        @Bean
        @ServiceConnection
        PostgreSQLContainer postgres() {
            return new PostgreSQLContainer(
                    DockerImageName.parse("postgis/postgis:16-3.4").asCompatibleSubstituteFor("postgres"));
        }

        @Bean @Primary TestClock testClock() { return new TestClock(); }
        @Bean @Primary FakePaymentGateway fakePaymentGateway() { return new FakePaymentGateway(); }
        @Bean @Primary FakeSmsSender fakeSmsSender() { return new FakeSmsSender(); }
    }
}
