-- What was wrong, as a quick choice. UNSAFE is never shown to the provider (A-30).
ALTER TABLE cases DROP CONSTRAINT cases_kind_check,
    ADD CONSTRAINT cases_kind_check CHECK (kind IN ('LATE_FEE', 'NOBODY_ARRIVED', 'CLIENT_ABSENT', 'NO_QUOTE', 'RETURN_FAILED', 'CASH_REQUEST',
        'MANY_DECLINES', 'ODD_REQUEST', 'HELD_PAYOUT', 'NOT_FINISHED', 'DISPUTE', 'SAFETY')),
    ADD COLUMN problem VARCHAR(20) CHECK (problem IN ('NOT_FINISHED', 'BROKEN', 'CASH', 'OTHER', 'UNSAFE'));

-- With two admins, a large decision never happens by itself. The others are reminded, then the owner is told.
ALTER TABLE approvals ADD COLUMN reminded_at TIMESTAMPTZ, ADD COLUMN owner_told_at TIMESTAMPTZ;
INSERT INTO settings (key, description, value, starting_value, lowest, highest) VALUES
    ('approval_remind_hours', 'The other admins are reminded of a large decision, hours', 12, 12, 6, 24),
    ('approval_owner_hours', 'A large decision goes to the owner, or happens if there is only one admin, hours', 24, 24, 12, 48);

UPDATE settings SET value = 24, starting_value = 24, lowest = 12, highest = 48 WHERE key = 'payout_number_hold_hours';

-- M-Pesa's own code, so that we can say what it means and whether sending again can work
ALTER TABLE payout_attempts ADD COLUMN code VARCHAR(20);
ALTER TABLE refund_attempts ADD COLUMN code VARCHAR(20);

-- "I no longer have this number": an admin compares the ID with the person. The photos are encrypted, and deleted 7 days after the decision.
CREATE TABLE payout_number_checks (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    provider_id UUID NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    new_phone   VARCHAR(20) NOT NULL CHECK (new_phone ~ '^\+254[17][0-9]{8}$'),
    id_photo    BYTEA,
    selfie      BYTEA,
    status      VARCHAR(10) NOT NULL CHECK (status IN ('PENDING', 'APPROVED', 'REFUSED')),
    asked_at    TIMESTAMPTZ NOT NULL,
    decided_at  TIMESTAMPTZ,
    reason      VARCHAR(500),
    CHECK ((status = 'PENDING') = (decided_at IS NULL))
);
CREATE UNIQUE INDEX one_number_check ON payout_number_checks (provider_id) WHERE status = 'PENDING';
