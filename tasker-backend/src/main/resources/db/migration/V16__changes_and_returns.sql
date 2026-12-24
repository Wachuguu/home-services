-- What the client may have to pay besides the booking
ALTER TABLE charges DROP CONSTRAINT charges_kind_check,
    ADD CONSTRAINT charges_kind_check CHECK (kind IN ('BOOKING', 'SIZE', 'HOURS', 'LABOUR', 'EXTRA_LABOUR')),
    -- After this it cannot be paid any more. Empty for the booking: see jobs.pay_by
    ADD COLUMN pay_by TIMESTAMPTZ;

-- Something that both sides must agree on during the job: the labour quote, another size, extra hours or extra labour.
CREATE TABLE changes (
    id             UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    job_id         UUID NOT NULL REFERENCES jobs (id) ON DELETE CASCADE,
    kind           VARCHAR(20) NOT NULL CHECK (kind IN ('SIZE', 'HOURS', 'LABOUR', 'EXTRA_LABOUR')),
    sent_by        VARCHAR(10) NOT NULL CHECK (sent_by IN ('CLIENT', 'PROVIDER')),
    size_id        INTEGER REFERENCES service_sizes (id),
    hours          INTEGER CHECK (hours > 0),
    labour_kes     INTEGER CHECK (labour_kes > 0),
    -- Worked out by the server. Less than zero goes back to the client.
    due_kes        INTEGER NOT NULL,
    reason         VARCHAR(500),
    photo_id       UUID REFERENCES job_photos (id) ON DELETE SET NULL,
    -- REPLACED: a quote that was revised
    status         VARCHAR(10) NOT NULL CHECK (status IN ('OPEN', 'APPROVED', 'PAID', 'DECLINED', 'WITHDRAWN', 'EXPIRED', 'REPLACED')),
    charge_id      UUID UNIQUE REFERENCES charges (id) ON DELETE CASCADE,
    sent_at        TIMESTAMPTZ NOT NULL,
    answer_by      TIMESTAMPTZ NOT NULL,
    paid_at        TIMESTAMPTZ,
    decline_reason VARCHAR(20)
);
CREATE UNIQUE INDEX one_open_change ON changes (job_id) WHERE status IN ('OPEN', 'APPROVED');
CREATE INDEX idx_changes_job ON changes (job_id);
CREATE INDEX idx_changes_deadline ON changes (answer_by) WHERE status IN ('OPEN', 'APPROVED');

-- One per quote job. The agreed time itself is jobs.starts_at.
CREATE TABLE return_visits (
    job_id       UUID PRIMARY KEY REFERENCES jobs (id) ON DELETE CASCADE,
    latest_at    TIMESTAMPTZ NOT NULL,
    agreed       BOOLEAN NOT NULL DEFAULT false,
    moved        BOOLEAN NOT NULL DEFAULT false,
    proposed_for TIMESTAMPTZ,
    proposed_by  VARCHAR(10) CHECK (proposed_by IN ('CLIENT', 'PROVIDER')),
    CHECK ((proposed_for IS NULL) = (proposed_by IS NULL))
);

ALTER TABLE jobs
    -- The whole labour price of a quote job, with extras. price_kes stays the call-out fee.
    ADD COLUMN labour_kes INTEGER CHECK (labour_kes > 0),
    ADD COLUMN finished_at TIMESTAMPTZ,
    -- Only the visit happened, so only the call-out fee is left to decide about.
    ADD COLUMN visit_only BOOLEAN NOT NULL DEFAULT false;

ALTER TABLE job_photos DROP CONSTRAINT job_photos_kind_check,
    ADD CONSTRAINT job_photos_kind_check CHECK (kind IN ('REQUEST', 'WORK_AREA', 'CHANGE', 'FINISH'));

ALTER TABLE cases DROP CONSTRAINT cases_kind_check,
    ADD CONSTRAINT cases_kind_check CHECK (kind IN ('LATE_FEE', 'NOBODY_ARRIVED', 'CLIENT_ABSENT', 'NO_QUOTE', 'RETURN_FAILED', 'CASH_REQUEST',
        'MANY_DECLINES', 'ODD_REQUEST')),
    DROP CONSTRAINT cases_outcome_check,
    ADD CONSTRAINT cases_outcome_check CHECK (outcome IN ('AWARD', 'REFUND', 'REBOOK', 'NOTED')),
    ADD COLUMN note VARCHAR(500);

INSERT INTO settings (key, description, value, starting_value, lowest, highest) VALUES
    ('size_change_minutes', '"Size is different" after arriving, minutes', 15, 15, 8, 30),
    ('extra_labour_percent', 'All extra labour together, percent of the first quote', 50, 50, 25, 100);
