-- Money to providers is now sent. It goes to the account's phone, unless the provider chose another number.
ALTER TABLE users ADD COLUMN payout_phone VARCHAR(20) CHECK (payout_phone ~ '^\+254[17][0-9]{8}$'),
    ADD COLUMN payout_phone_changed_at TIMESTAMPTZ;
ALTER TABLE codes DROP CONSTRAINT codes_purpose_check,
    ADD CONSTRAINT codes_purpose_check CHECK (purpose IN ('VERIFY_PHONE', 'LOGIN', 'RESET_PASSWORD', 'AUTHENTICATOR', 'SET_UP_AUTHENTICATOR', 'PAYOUT_NUMBER'));

ALTER TABLE payouts DROP CONSTRAINT payouts_status_check,
    ADD CONSTRAINT payouts_status_check CHECK (status IN ('READY', 'SENT', 'UNKNOWN', 'FAILED', 'DONE')),
    ADD COLUMN done_at TIMESTAMPTZ;
CREATE INDEX idx_payouts_open ON payouts (status, created_at) WHERE status <> 'DONE';

-- The same as refund_attempts. The phone is the number at the moment of sending. A reversal has none.
ALTER TABLE refund_attempts ADD COLUMN phone VARCHAR(20);
CREATE TABLE payout_attempts (
    id                  UUID PRIMARY KEY, -- also our own ID at M-Pesa, saved before sending
    payout_id           UUID NOT NULL REFERENCES payouts (id) ON DELETE CASCADE,
    number              INTEGER NOT NULL,
    method              VARCHAR(10) NOT NULL CHECK (method = 'PAYOUT'),
    phone               VARCHAR(20) NOT NULL,
    token_hash          CHAR(64) NOT NULL UNIQUE,
    question_token_hash CHAR(64) UNIQUE,
    mpesa_id            VARCHAR(100),
    receipt             VARCHAR(50),
    problem             TEXT,
    sent_at             TIMESTAMPTZ NOT NULL,
    next_question_at    TIMESTAMPTZ,
    UNIQUE (payout_id, number)
);

-- While set, no money of this job moves (ADM-06).
ALTER TABLE jobs ADD COLUMN frozen_at TIMESTAMPTZ;

-- What the nightly check found: our records and M-Pesa, or our records among themselves, do not agree (PAY-07).
CREATE TABLE differences (
    id        UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    kind      VARCHAR(20) NOT NULL,
    source_id UUID NOT NULL, -- the payment, refund, payout or job
    job_id    UUID NOT NULL REFERENCES jobs (id) ON DELETE CASCADE,
    text      VARCHAR(300) NOT NULL,
    found_at  TIMESTAMPTZ NOT NULL,
    closed_at TIMESTAMPTZ,
    UNIQUE (kind, source_id)
);
