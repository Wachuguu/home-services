-- What a client owes for a job. One can be open at a time.
CREATE TABLE charges (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    job_id     UUID NOT NULL REFERENCES jobs (id) ON DELETE CASCADE,
    kind       VARCHAR(20) NOT NULL CHECK (kind IN ('BOOKING')),
    amount_kes INTEGER NOT NULL CHECK (amount_kes > 0),
    -- CLOSED: no longer needed. Money that still comes for it goes back in full.
    status     VARCHAR(10) NOT NULL CHECK (status IN ('OPEN', 'PAID', 'CLOSED')),
    created_at TIMESTAMPTZ NOT NULL
);
CREATE UNIQUE INDEX one_open_charge ON charges (job_id) WHERE status = 'OPEN';
CREATE INDEX idx_charges_job ON charges (job_id);
INSERT INTO charges (job_id, kind, amount_kes, status, created_at)
SELECT id, 'BOOKING', price_kes, 'OPEN', updated_at FROM jobs WHERE status = 'ACCEPTED';

-- Every movement of money, written once (PAY-07). No foreign keys, so the records outlive what they describe.
CREATE TABLE ledger_tx (
    id        BIGSERIAL PRIMARY KEY,
    job_id    UUID NOT NULL,
    kind      VARCHAR(20) NOT NULL CHECK (kind IN ('PAYMENT', 'REFUND_DECIDED', 'REFUND_SENT')),
    source_id UUID NOT NULL, -- the payment or refund
    at        TIMESTAMPTZ NOT NULL,
    UNIQUE (kind, source_id)
);
CREATE INDEX idx_ledger_tx_job ON ledger_tx (job_id);

-- Plus is money in our M-Pesa account, minus is what we owe: held for the job, or a refund on its way.
CREATE TABLE ledger_entries (
    tx_id      BIGINT NOT NULL REFERENCES ledger_tx (id),
    account    VARCHAR(20) NOT NULL CHECK (account IN ('MPESA', 'HELD', 'REFUND_DUE')),
    amount_kes INTEGER NOT NULL CHECK (amount_kes <> 0),
    PRIMARY KEY (tx_id, account)
);

-- Runs when the change is saved: each movement adds up to zero, and a job never gives out more than it holds.
CREATE FUNCTION check_ledger() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    movement BIGINT := CASE WHEN TG_TABLE_NAME = 'ledger_tx' THEN (to_jsonb(NEW) ->> 'id')::bigint ELSE (to_jsonb(NEW) ->> 'tx_id')::bigint END;
BEGIN
    IF (SELECT count(*) < 2 OR sum(amount_kes) <> 0 FROM ledger_entries WHERE tx_id = movement) THEN
        RAISE EXCEPTION 'Money movement % does not add up', movement;
    END IF;
    IF EXISTS (SELECT 1 FROM ledger_entries e JOIN ledger_tx t ON t.id = e.tx_id
               WHERE t.job_id = (SELECT job_id FROM ledger_tx WHERE id = movement) AND e.account <> 'MPESA'
               GROUP BY e.account HAVING sum(e.amount_kes) > 0) THEN
        RAISE EXCEPTION 'Money movement % gives out more than there is', movement;
    END IF;
    RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER ledger_tx_adds_up AFTER INSERT ON ledger_tx DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION check_ledger();
CREATE CONSTRAINT TRIGGER ledger_entries_add_up AFTER INSERT ON ledger_entries DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION check_ledger();

-- Exactly what M-Pesa sent us, kept as evidence.
CREATE TABLE mpesa_inbox (
    id        BIGSERIAL PRIMARY KEY,
    kind      VARCHAR(20) NOT NULL,
    source_id UUID NOT NULL, -- the payment or refund it is about
    body      TEXT NOT NULL,
    at        TIMESTAMPTZ NOT NULL
);

CREATE TRIGGER ledger_tx_is_permanent BEFORE UPDATE OR DELETE OR TRUNCATE ON ledger_tx
    FOR EACH STATEMENT EXECUTE FUNCTION refuse_change();
CREATE TRIGGER ledger_entries_are_permanent BEFORE UPDATE OR DELETE OR TRUNCATE ON ledger_entries
    FOR EACH STATEMENT EXECUTE FUNCTION refuse_change();
CREATE TRIGGER mpesa_inbox_is_permanent BEFORE UPDATE OR DELETE OR TRUNCATE ON mpesa_inbox
    FOR EACH STATEMENT EXECUTE FUNCTION refuse_change();
