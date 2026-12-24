package com.tasker.payment;

import com.tasker.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** PAY-07: every shilling is explained, and the records cannot be changed. The database itself guards this. */
class LedgerTest extends IntegrationTest {

    @Autowired Ledger ledger;
    @Autowired TransactionTemplate tx;

    private final UUID job = UUID.randomUUID();

    private Ledger.Balance balance() {
        return tx.execute(s -> ledger.of(job));
    }

    @Test
    void receivedIsAlwaysRefundsPlusHeld() {
        tx.executeWithoutResult(s -> ledger.received(job, UUID.randomUUID(), 2500));
        assertThat(balance()).isEqualTo(new Ledger.Balance(2500, 0, 0, 2500));
        UUID refund = UUID.randomUUID();
        tx.executeWithoutResult(s -> ledger.refundDecided(job, refund, 1000));
        assertThat(balance()).isEqualTo(new Ledger.Balance(2500, 1000, 0, 1500));
        tx.executeWithoutResult(s -> ledger.refundSent(job, refund, 1000));
        assertThat(balance()).isEqualTo(new Ledger.Balance(2500, 0, 1000, 1500));
    }

    @Test
    void theSameMoneyCannotBeWrittenTwice() {
        UUID payment = UUID.randomUUID();
        tx.executeWithoutResult(s -> ledger.received(job, payment, 2500));
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> ledger.received(job, payment, 2500))).isInstanceOf(RuntimeException.class);
        assertThat(balance().received()).isEqualTo(2500);
    }

    @Test
    void moreThanWeHoldCannotBeGivenBack() {
        tx.executeWithoutResult(s -> ledger.received(job, UUID.randomUUID(), 2500));
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> ledger.refundDecided(job, UUID.randomUUID(), 2501))).isInstanceOf(RuntimeException.class);
        assertThat(balance().held()).isEqualTo(2500);
    }

    @Test
    void aMovementThatDoesNotAddUpIsRefused() {
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> {
            Long id = db.queryForObject("INSERT INTO ledger_tx (job_id, kind, source_id, at) VALUES (?, 'PAYMENT', ?, now()) RETURNING id",
                    Long.class, job, UUID.randomUUID());
            db.update("INSERT INTO ledger_entries VALUES (?, 'MPESA', 2500), (?, 'HELD', -2499)", id, id);
        })).isInstanceOf(RuntimeException.class);
        assertThat(balance()).isEqualTo(new Ledger.Balance(0, 0, 0, 0));
    }

    @ParameterizedTest
    @ValueSource(strings = {"UPDATE ledger_entries SET amount_kes = 1", "DELETE FROM ledger_entries", "TRUNCATE ledger_tx CASCADE",
            "UPDATE ledger_tx SET at = now()", "DELETE FROM ledger_tx", "UPDATE mpesa_inbox SET body = ''", "DELETE FROM mpesa_inbox"})
    void recordsCannotBeChanged(String attack) {
        tx.executeWithoutResult(s -> ledger.received(job, UUID.randomUUID(), 2500));
        assertThatThrownBy(() -> db.execute(attack)).isInstanceOf(RuntimeException.class);
        assertThat(balance().received()).isEqualTo(2500);
    }
}
