package com.tasker.support;

import com.tasker.account.Sessions;
import com.tasker.sms.SmsOutbox;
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

import java.util.UUID;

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

    @Autowired protected Sessions sessions;

    protected People people;

    /** Logged in as this person, without going through the login screen. */
    protected String tokenOf(UUID userId) {
        return sessions.start(userId).accessToken();
    }

    protected String adminToken() {
        return tokenOf(db.queryForObject("INSERT INTO users (full_name, phone_number, password_hash, role) "
                + "VALUES ('Boss', '+254711000009', 'x', 'ADMIN') RETURNING id", UUID.class));
    }

    protected int cleaning() {
        return db.queryForObject("SELECT id FROM services WHERE name = 'House cleaning'", Integer.class);
    }

    protected int oneBedroom() {
        return db.queryForObject("SELECT id FROM service_sizes WHERE service_id = ? AND name = '1 bedroom'", Integer.class, cleaning());
    }

    /** A house cleaning job in any status, without walking the whole way there. */
    protected UUID testJob(String status, UUID client, UUID provider) {
        boolean open = status.equals("REQUESTED");
        UUID job = db.queryForObject("INSERT INTO jobs (client_id, provider_id, category_id, size_id, pricing_type, status, starts_at, area_id, "
                + "estate, landmark, unit_price_kes, price_kes, commission_percent, pay_by, last_activity_at) "
                + "SELECT ?, ?, s.id, z.id, 'FIXED', ?, timestamptz '2027-01-06 07:00Z', (SELECT min(id) FROM areas), 'Olekasasi', 'Blue gate', "
                + "2500, 2500, 10, timestamptz '2027-01-04 06:30Z', timestamptz '2027-01-04 06:00Z' "
                + "FROM services s JOIN service_sizes z ON z.service_id = s.id AND z.name = '1 bedroom' RETURNING id",
                UUID.class, client, open ? null : provider, status);
        if (open && provider != null) {
            db.update("INSERT INTO job_invitations (job_id, provider_id, status, asked_at, answer_by) "
                    + "VALUES (?, ?, 'WAITING', timestamptz '2027-01-04 06:00Z', timestamptz '2027-01-04 07:00Z')", job, provider);
        }
        if (status.equals("ACCEPTED")) {
            db.update("INSERT INTO charges (job_id, kind, amount_kes, status, created_at) VALUES (?, 'BOOKING', 2500, 'OPEN', ?)",
                    job, java.sql.Timestamp.from(clock.instant()));
        }
        return job;
    }

    @BeforeEach
    void startClean() {
        db.execute("TRUNCATE users, attempts CASCADE");
        clock.reset();
        mpesa.reset();
        sms.reset();
        people = new People(mvc, sms);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Fakes {

        @Bean
        @ServiceConnection
        PostgreSQLContainer postgres() {
            return TestDatabase.create();
        }

        @Bean @Primary TestClock testClock() { return new TestClock(); }
        @Bean @Primary FakePaymentGateway fakePaymentGateway() { return new FakePaymentGateway(); }
        /** Sends at once instead of in the background, so a test can read the message. */
        @Bean @Primary SmsOutbox smsOutbox(FakeSmsSender sender) {
            return new SmsOutbox(sender) {
                @Override public void send(String phone, String text) { deliver(phone, text); }
            };
        }

        @Bean @Primary FakeSmsSender fakeSmsSender() { return new FakeSmsSender(); }
    }
}
