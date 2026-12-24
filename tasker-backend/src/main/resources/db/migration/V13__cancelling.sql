-- Money that belongs to the provider now, but was not sent yet
ALTER TABLE ledger_tx DROP CONSTRAINT ledger_tx_kind_check,
    ADD CONSTRAINT ledger_tx_kind_check CHECK (kind IN ('PAYMENT', 'REFUND_DECIDED', 'REFUND_SENT', 'PAYOUT_DECIDED'));
ALTER TABLE ledger_entries DROP CONSTRAINT ledger_entries_account_check,
    ADD CONSTRAINT ledger_entries_account_check CHECK (account IN ('MPESA', 'HELD', 'REFUND_DUE', 'PROVIDER_DUE'));

-- One per job. Sending it comes with the payouts in Group 7.
CREATE TABLE payouts (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    job_id      UUID NOT NULL UNIQUE REFERENCES jobs (id) ON DELETE CASCADE,
    provider_id UUID NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    amount_kes  INTEGER NOT NULL CHECK (amount_kes > 0),
    reason      VARCHAR(30) NOT NULL,
    status      VARCHAR(10) NOT NULL CHECK (status IN ('READY')),
    created_at  TIMESTAMPTZ NOT NULL
);
CREATE INDEX idx_payouts_provider ON payouts (provider_id, created_at);

-- What only an admin can decide, with a deadline.
CREATE TABLE cases (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    job_id      UUID NOT NULL REFERENCES jobs (id) ON DELETE CASCADE,
    provider_id UUID NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    kind        VARCHAR(20) NOT NULL CHECK (kind IN ('LATE_FEE', 'NOBODY_ARRIVED')),
    -- The money in doubt, when only a part is
    amount_kes  INTEGER CHECK (amount_kes > 0),
    status      VARCHAR(10) NOT NULL CHECK (status IN ('OPEN', 'CLOSED')),
    opened_at   TIMESTAMPTZ NOT NULL,
    -- The other side may still answer before this.
    ready_at    TIMESTAMPTZ NOT NULL,
    decide_by   TIMESTAMPTZ NOT NULL,
    -- Empty when it solved itself, for example because the provider arrived after all
    outcome     VARCHAR(10) CHECK (outcome IN ('AWARD', 'REFUND')),
    closed_at   TIMESTAMPTZ
);
CREATE UNIQUE INDEX one_open_case ON cases (job_id, kind) WHERE status = 'OPEN';
CREATE INDEX idx_cases_open ON cases (decide_by) WHERE status = 'OPEN';

-- A large decision waits for a second admin, or for 24 hours.
CREATE TABLE approvals (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    job_id      UUID NOT NULL REFERENCES jobs (id) ON DELETE CASCADE,
    case_id     UUID REFERENCES cases (id) ON DELETE CASCADE, -- empty: cancel the job
    outcome     VARCHAR(10) NOT NULL,
    largest_kes INTEGER NOT NULL,
    reason      VARCHAR(500) NOT NULL,
    asked_by    UUID NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    asked_at    TIMESTAMPTZ NOT NULL,
    runs_at     TIMESTAMPTZ NOT NULL,
    -- NOT_POSSIBLE: the job had moved on when the time came
    status      VARCHAR(15) NOT NULL CHECK (status IN ('WAITING', 'DONE', 'REFUSED', 'NOT_POSSIBLE')),
    answered_by UUID REFERENCES users (id) ON DELETE CASCADE,
    CHECK (answered_by <> asked_by OR status = 'REFUSED')
);
CREATE UNIQUE INDEX one_waiting_approval ON approvals (job_id) WHERE status = 'WAITING';
