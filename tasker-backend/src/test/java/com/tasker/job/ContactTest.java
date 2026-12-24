package com.tasker.job;

import com.tasker.support.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Duration;
import java.util.UUID;

import static com.tasker.support.People.read;
import static org.assertj.core.api.Assertions.assertThat;

/** BOOK-06: phone numbers and the exact place, only for a paid job, and each view is recorded. */
class ContactTest extends IntegrationTest {

    private String amina, mary;
    private UUID aminaId, maryId;

    @BeforeEach
    void two() throws Exception {
        amina = people.verified("Amina Yusuf", "0711000001", "CLIENT");
        mary = people.verified("Mary Wanjiku", "0711000002", "PROVIDER");
        aminaId = UUID.fromString(read(people.get("me", amina), "$.id"));
        maryId = UUID.fromString(read(people.get("me", mary), "$.id"));
    }

    @Test
    void afterPaymentBothSidesSeeWhatTheyNeed() throws Exception {
        UUID job = testJob("BOOKED", aminaId, maryId);
        var forMary = people.get("jobs/" + job + "/contact", mary);
        assertThat(read(forMary, "$.name")).isEqualTo("Amina Yusuf");
        assertThat(read(forMary, "$.phoneNumber")).isEqualTo("+254711000001");
        assertThat(read(forMary, "$.estate")).isEqualTo("Olekasasi");
        assertThat(read(forMary, "$.landmark")).isEqualTo("Blue gate");
        assertThat(read(people.get("jobs/" + job + "/contact", amina), "$.phoneNumber")).isEqualTo("+254711000002");
        assertThat(db.queryForObject("SELECT count(*) FROM contact_views WHERE job_id = ?", Integer.class, job)).isEqualTo(2);
        assertThat(people.get("jobs/" + job, mary).getContentAsString()).as("the job itself never carries it").doesNotContain("0711", "254711", "Olekasasi");
    }

    @ParameterizedTest(name = "{0}: client {1}, provider {2}")
    @CsvSource({"REQUESTED, 409, 403", "ACCEPTED, 409, 409", "BOOKED, 200, 200", "ON_THE_WAY, 200, 200", "INSPECTING, 200, 200", "IN_PROGRESS, 200, 200",
            "RETURN_DUE, 200, 200", "AWAITING_CONFIRMATION, 200, 200", "DISPUTED, 200, 200", "CANCELLED, 409, 409"})
    void onlyWhilePaid(String status, int client, int provider) throws Exception {
        UUID job = testJob(status, aminaId, maryId);
        assertThat(people.get("jobs/" + job + "/contact", amina).getStatus()).isEqualTo(client);
        assertThat(people.get("jobs/" + job + "/contact", mary).getStatus()).isEqualTo(provider);
        assertThat(db.queryForObject("SELECT count(*) FROM contact_views WHERE job_id = ?", Integer.class, job)).isEqualTo(client == 200 ? 2 : 0);
    }

    @Test
    void itClosesSevenDaysAfterTheEnd() throws Exception {
        UUID job = testJob("COMPLETED", aminaId, maryId);
        db.update("INSERT INTO job_events (job_id, at, role, step, from_status, to_status) VALUES (?, ?, 'CLIENT', 'CONFIRM', 'AWAITING_CONFIRMATION', 'COMPLETED')",
                job, java.sql.Timestamp.from(clock.instant()));
        assertThat(people.get("jobs/" + job + "/contact", mary).getStatus()).isEqualTo(200);
        clock.advance(Duration.ofDays(7));
        assertThat(people.get("jobs/" + job + "/contact", tokenOf(maryId)).getStatus()).isEqualTo(409);
        assertThat(people.get("jobs/" + job + "/contact", adminToken()).getStatus()).as("an admin can help").isEqualTo(200);
    }
}
