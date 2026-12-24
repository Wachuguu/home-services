package com.tasker.payment;

import com.tasker.support.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static com.tasker.support.People.read;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** A charge is what the client owes: the agreed price, and never more than one open at a time. */
class ChargeTest extends IntegrationTest {

    private String amina, mary;
    private UUID job;

    @BeforeEach
    void maryIsAskedAndAccepts() throws Exception {
        amina = people.verified("Amina Yusuf", "0711000001", "CLIENT");
        mary = people.verified("Mary Wanjiku", "0711000002", "PROVIDER");
        job = testJob("REQUESTED", UUID.fromString(read(people.get("me", amina), "$.id")), UUID.fromString(read(people.get("me", mary), "$.id")));
        assertThat(charges()).isEmpty();
        assertThat(people.post("jobs/" + job + "/accept", mary, null).getStatus()).isEqualTo(200);
    }

    private java.util.List<String> charges() {
        return db.queryForList("SELECT amount_kes || ' ' || status FROM charges WHERE job_id = ?", String.class, job);
    }

    @Test
    void acceptingMakesOneChargeWithTheAgreedPrice() throws Exception {
        assertThat(charges()).containsExactly("2500 OPEN");
        people.post("jobs/" + job + "/accept", mary, null);
        assertThat(charges()).as("the same tap again").containsExactly("2500 OPEN");
        assertThatThrownBy(() -> db.update("INSERT INTO charges (job_id, kind, amount_kes, status, created_at) VALUES (?, 'BOOKING', 9, 'OPEN', now())", job))
                .isInstanceOf(RuntimeException.class);
    }

    @Test
    void steppingBackClosesTheCharge() throws Exception {
        people.post("jobs/" + job + "/withdraw", mary, null);
        assertThat(charges()).containsExactly("2500 CLOSED");
    }

    @Test
    void cancellingClosesTheCharge() throws Exception {
        people.post("jobs/" + job + "/cancel", amina, null);
        assertThat(charges()).containsExactly("2500 CLOSED");
    }
}
