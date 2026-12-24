-- The old payments held test data only.
DROP TABLE payments;

-- One request to M-Pesa for a charge. Only M-Pesa's answer to our own question makes it SUCCEEDED.
CREATE TABLE payment_attempts (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    job_id        UUID NOT NULL REFERENCES jobs (id) ON DELETE CASCADE,
    charge_id     UUID NOT NULL REFERENCES charges (id) ON DELETE CASCADE,
    client_id     UUID NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    request_key   VARCHAR(100) NOT NULL,
    phone         VARCHAR(20) NOT NULL,
    amount_kes    INTEGER NOT NULL CHECK (amount_kes > 0),
    status        VARCHAR(10) NOT NULL CHECK (status IN ('CREATED', 'PENDING', 'UNKNOWN', 'REVIEW', 'SUCCEEDED', 'FAILED')),
    -- M-Pesa's messages come to an address with this secret. Only its hash is kept.
    token_hash    CHAR(64) NOT NULL UNIQUE,
    checkout_id   VARCHAR(100) UNIQUE,
    receipt       VARCHAR(50) UNIQUE,
    failure       VARCHAR(30),
    -- Set when a message did not fit. This money is never used for the job.
    problem       TEXT,
    -- Paid for the charge. False for money that came too late or twice.
    applied       BOOLEAN NOT NULL DEFAULT false,
    created_at    TIMESTAMPTZ NOT NULL,
    next_check_at TIMESTAMPTZ,
    UNIQUE (job_id, request_key)
);
CREATE UNIQUE INDEX one_active_payment ON payment_attempts (job_id) WHERE status IN ('CREATED', 'PENDING', 'UNKNOWN', 'REVIEW');
CREATE UNIQUE INDEX one_payment_for_a_charge ON payment_attempts (charge_id) WHERE applied;
CREATE INDEX idx_payment_checks ON payment_attempts (next_check_at) WHERE next_check_at IS NOT NULL;
CREATE INDEX idx_payments_phone ON payment_attempts (phone, created_at);
CREATE INDEX idx_payments_client ON payment_attempts (client_id, created_at);

-- Money going back, always to the phone that paid.
CREATE TABLE refunds (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    job_id     UUID NOT NULL REFERENCES jobs (id) ON DELETE CASCADE,
    payment_id UUID NOT NULL REFERENCES payment_attempts (id) ON DELETE CASCADE,
    amount_kes INTEGER NOT NULL CHECK (amount_kes > 0),
    reason     VARCHAR(30) NOT NULL,
    status     VARCHAR(10) NOT NULL CHECK (status IN ('READY', 'SENT', 'UNKNOWN', 'FAILED', 'DONE')),
    created_at TIMESTAMPTZ NOT NULL,
    done_at    TIMESTAMPTZ
);
CREATE INDEX idx_refunds_job ON refunds (job_id);
CREATE INDEX idx_refunds_open ON refunds (status, created_at) WHERE status <> 'DONE';

-- Each try to send it. A new one is only made after M-Pesa said the last one failed.
CREATE TABLE refund_attempts (
    id                  UUID PRIMARY KEY, -- also our own ID at M-Pesa, saved before sending
    refund_id           UUID NOT NULL REFERENCES refunds (id) ON DELETE CASCADE,
    number              INTEGER NOT NULL,
    method              VARCHAR(10) NOT NULL CHECK (method IN ('REVERSAL', 'PAYOUT')),
    token_hash          CHAR(64) NOT NULL UNIQUE,
    question_token_hash CHAR(64) UNIQUE,
    mpesa_id            VARCHAR(100),
    receipt             VARCHAR(50),
    problem             TEXT,
    sent_at             TIMESTAMPTZ NOT NULL,
    next_question_at    TIMESTAMPTZ,
    UNIQUE (refund_id, number)
);
