-- From a request to an accepted job. There are only test jobs, so none are kept (A-25).
TRUNCATE jobs CASCADE;
ALTER TABLE jobs
    DROP CONSTRAINT jobs_status_check,
    ADD CONSTRAINT jobs_status_check CHECK (status IN ('REQUESTED', 'ACCEPTED', 'BOOKED', 'ON_THE_WAY', 'INSPECTING', 'IN_PROGRESS',
        'RETURN_DUE', 'AWAITING_CONFIRMATION', 'DISPUTED', 'COMPLETED', 'CANCELLED')),
    DROP COLUMN title, DROP COLUMN address, DROP COLUMN scheduled_at, DROP COLUMN started_at, DROP COLUMN completed_at,
    DROP COLUMN estimated_cost, DROP COLUMN final_cost,
    ADD COLUMN pricing_type        VARCHAR(10) NOT NULL,
    ADD COLUMN size_id             INTEGER REFERENCES service_sizes (id),
    ADD COLUMN hours               INTEGER,
    ADD COLUMN starts_at           TIMESTAMPTZ NOT NULL,
    ADD COLUMN area_id             INTEGER NOT NULL REFERENCES areas (id),
    -- The provider sees these two only after payment (A-21).
    ADD COLUMN estate              VARCHAR(120) NOT NULL,
    ADD COLUMN landmark            VARCHAR(200) NOT NULL,
    -- Saved when the client chooses a provider, and never changed by a later price or setting (PRICE-03).
    ADD COLUMN unit_price_kes      INTEGER,
    ADD COLUMN price_kes           INTEGER CHECK (price_kes > 0),
    ADD COLUMN commission_percent  INTEGER CHECK (commission_percent BETWEEN 0 AND 20),
    ADD COLUMN late_cancel_kes     INTEGER,
    ADD COLUMN late_cancel_percent INTEGER,
    ADD COLUMN pay_by              TIMESTAMPTZ,
    ADD COLUMN last_activity_at    TIMESTAMPTZ NOT NULL,
    ADD CONSTRAINT size_or_hours CHECK (CASE pricing_type WHEN 'FIXED' THEN size_id IS NOT NULL AND hours IS NULL
        WHEN 'HOURLY' THEN size_id IS NULL AND hours > 0 ELSE size_id IS NULL AND hours IS NULL END),
    ADD CONSTRAINT provider_and_price CHECK (status IN ('REQUESTED', 'CANCELLED') OR (provider_id IS NOT NULL AND price_kes IS NOT NULL));

CREATE TABLE job_answers (
    job_id      UUID NOT NULL REFERENCES jobs (id) ON DELETE CASCADE,
    question_id INTEGER NOT NULL REFERENCES service_questions (id),
    question    VARCHAR(200) NOT NULL,
    answer      VARCHAR(300) NOT NULL,
    PRIMARY KEY (job_id, question_id)
);

CREATE TABLE job_invitations (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    job_id      UUID NOT NULL REFERENCES jobs (id) ON DELETE CASCADE,
    provider_id UUID NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    status      VARCHAR(10) NOT NULL CHECK (status IN ('WAITING', 'ACCEPTED', 'DECLINED', 'WITHDRAWN', 'EXPIRED', 'RELEASED')),
    asked_at    TIMESTAMPTZ NOT NULL,
    answer_by   TIMESTAMPTZ NOT NULL,
    restarted   BOOLEAN NOT NULL DEFAULT false
);
CREATE UNIQUE INDEX one_open_invitation ON job_invitations (job_id) WHERE status IN ('WAITING', 'ACCEPTED');
CREATE INDEX idx_invitations_provider ON job_invitations (provider_id) WHERE status = 'WAITING';

CREATE TABLE job_questions (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    job_id        UUID NOT NULL REFERENCES jobs (id) ON DELETE CASCADE,
    question_id   INTEGER NOT NULL REFERENCES service_questions (id),
    asked_by      UUID NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    question      VARCHAR(200) NOT NULL,
    choices       TEXT[],
    asked_at      TIMESTAMPTZ NOT NULL,
    answer        VARCHAR(300)
);
CREATE UNIQUE INDEX one_open_question ON job_questions (job_id) WHERE answer IS NULL;

-- Who did what and when. No foreign keys, so the history outlives what it describes.
CREATE TABLE job_events (
    id          BIGSERIAL PRIMARY KEY,
    job_id      UUID NOT NULL,
    at          TIMESTAMPTZ NOT NULL,
    role        VARCHAR(10) NOT NULL,
    person_id   UUID,
    step        VARCHAR(30) NOT NULL,
    from_status VARCHAR(30),
    to_status   VARCHAR(30) NOT NULL
);
CREATE INDEX idx_job_events_job ON job_events (job_id, id);
CREATE TRIGGER job_events_are_permanent BEFORE UPDATE OR DELETE OR TRUNCATE ON job_events
    FOR EACH STATEMENT EXECUTE FUNCTION refuse_change();

-- A double tap or a retry gives the first answer again.
CREATE TABLE idempotency_keys (
    person_id UUID NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    key       VARCHAR(100) NOT NULL,
    request   VARCHAR(64) NOT NULL,
    job_id    UUID,
    at        TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (person_id, key)
);
