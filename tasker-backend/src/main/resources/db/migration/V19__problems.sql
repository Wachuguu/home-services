ALTER TABLE cases DROP CONSTRAINT cases_kind_check,
    ADD CONSTRAINT cases_kind_check CHECK (kind IN ('LATE_FEE', 'NOBODY_ARRIVED', 'CLIENT_ABSENT', 'NO_QUOTE', 'RETURN_FAILED', 'CASH_REQUEST',
        'MANY_DECLINES', 'ODD_REQUEST', 'HELD_PAYOUT', 'NOT_FINISHED', 'DISPUTE')),
    DROP CONSTRAINT cases_outcome_check,
    ADD CONSTRAINT cases_outcome_check CHECK (outcome IN ('AWARD', 'REFUND', 'REBOOK', 'NOTED', 'PAY', 'SPLIT')),
    -- Until then both sides can send photos and tell what happened. Empty: they were not asked
    ADD COLUMN evidence_until TIMESTAMPTZ,
    -- What was decided. The reason is sent to both sides
    ADD COLUMN refund_kes INTEGER,
    ADD COLUMN decision VARCHAR(500),
    ADD COLUMN warned_at TIMESTAMPTZ;
ALTER TABLE approvals ADD COLUMN refund_kes INTEGER;

-- What a client or provider tells about a problem. Photos are in job_photos.
CREATE TABLE case_evidence (
    id        UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    case_id   UUID NOT NULL REFERENCES cases (id) ON DELETE CASCADE,
    person_id UUID NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    role      VARCHAR(10) NOT NULL CHECK (role IN ('CLIENT', 'PROVIDER')),
    text      VARCHAR(500),
    photo_id  UUID UNIQUE REFERENCES job_photos (id) ON DELETE CASCADE,
    at        TIMESTAMPTZ NOT NULL,
    CHECK (text IS NOT NULL OR photo_id IS NOT NULL)
);
CREATE INDEX idx_case_evidence ON case_evidence (case_id, at);
ALTER TABLE job_photos DROP CONSTRAINT job_photos_kind_check,
    ADD CONSTRAINT job_photos_kind_check CHECK (kind IN ('REQUEST', 'WORK_AREA', 'CHANGE', 'FINISH', 'EVIDENCE'));

-- Each time an admin tried to reach the client
CREATE TABLE contact_attempts (
    id       UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    case_id  UUID NOT NULL REFERENCES cases (id) ON DELETE CASCADE,
    admin_id UUID NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    reached  BOOLEAN NOT NULL,
    note     VARCHAR(500) NOT NULL,
    at       TIMESTAMPTZ NOT NULL
);
CREATE INDEX idx_contact_attempts ON contact_attempts (case_id);

INSERT INTO settings (key, description, value, starting_value, lowest, highest) VALUES
    ('evidence_hours', 'Both sides can send evidence, hours', 24, 24, 12, 48),
    ('dispute_decision_hours', 'Admin decides a problem after the evidence, hours', 48, 48, 24, 96),
    ('contact_attempts', 'Tries to reach a silent client before paying the provider', 2, 2, 1, 4);
