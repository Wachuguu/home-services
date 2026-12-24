-- When the provider is paid without an answer from the client, unless something stops it
ALTER TABLE jobs ADD COLUMN confirm_by TIMESTAMPTZ,
    ADD COLUMN reminders_sent INTEGER NOT NULL DEFAULT 0;
UPDATE jobs SET confirm_by = finished_at + interval '48 hours' WHERE finished_at IS NOT NULL;
CREATE INDEX idx_jobs_confirm_by ON jobs (confirm_by) WHERE status = 'AWAITING_CONFIRMATION';

-- How we know that the client was told (A-17). The newest time of each kind is enough.
CREATE TABLE client_evidence (
    job_id UUID NOT NULL REFERENCES jobs (id) ON DELETE CASCADE,
    moment VARCHAR(10) NOT NULL CHECK (moment IN ('ARRIVAL', 'FINISH')),
    how    VARCHAR(10) NOT NULL CHECK (how IN ('APP')),
    at     TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (job_id, moment, how)
);

-- Our part, once a job is settled
ALTER TABLE ledger_tx DROP CONSTRAINT ledger_tx_kind_check,
    ADD CONSTRAINT ledger_tx_kind_check CHECK (kind IN ('PAYMENT', 'REFUND_DECIDED', 'REFUND_SENT', 'PAYOUT_DECIDED', 'PAYOUT_SENT', 'COMMISSION'));
ALTER TABLE ledger_entries DROP CONSTRAINT ledger_entries_account_check,
    ADD CONSTRAINT ledger_entries_account_check CHECK (account IN ('MPESA', 'HELD', 'REFUND_DUE', 'PROVIDER_DUE', 'COMMISSION'));

ALTER TABLE cases DROP CONSTRAINT cases_kind_check,
    ADD CONSTRAINT cases_kind_check CHECK (kind IN ('LATE_FEE', 'NOBODY_ARRIVED', 'CLIENT_ABSENT', 'NO_QUOTE', 'RETURN_FAILED', 'CASH_REQUEST',
        'MANY_DECLINES', 'ODD_REQUEST', 'HELD_PAYOUT', 'NOT_FINISHED')),
    -- Why a payout was stopped, with commas
    ADD COLUMN reasons VARCHAR(100);

INSERT INTO settings (key, description, value, starting_value, lowest, highest) VALUES
    ('confirm_reminder_hours', 'First reminder to confirm finished work, hours', 24, 24, 12, 48),
    ('confirm_last_reminder_hours', 'Last reminder to confirm finished work, hours', 40, 40, 20, 80);
