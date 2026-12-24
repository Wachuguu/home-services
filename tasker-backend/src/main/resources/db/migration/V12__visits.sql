-- One trip of the provider to the client. A new provider, a new time or a return visit gets a new row, and so a new code.
CREATE TABLE visits (
    id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    job_id           UUID NOT NULL REFERENCES jobs (id) ON DELETE CASCADE,
    provider_id      UUID NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    -- The code itself is never stored. It is calculated from the server's key, this row's ID and this number.
    code_version     INTEGER NOT NULL DEFAULT 1,
    wrong_tries      INTEGER NOT NULL DEFAULT 0,
    set_off_at       TIMESTAMPTZ,
    arrived_at       TIMESTAMPTZ,
    started_by_admin BOOLEAN NOT NULL DEFAULT false,
    -- Ended without arriving
    closed_at        TIMESTAMPTZ,
    created_at       TIMESTAMPTZ NOT NULL
);
CREATE UNIQUE INDEX one_open_visit ON visits (job_id) WHERE arrived_at IS NULL AND closed_at IS NULL;
CREATE INDEX idx_visits_job ON visits (job_id, created_at);
-- Test jobs that were already paid
INSERT INTO visits (job_id, provider_id, created_at) SELECT id, provider_id, updated_at FROM jobs WHERE status IN ('BOOKED', 'ON_THE_WAY');

-- How far the phone was from the job. We keep the distance, not where the person was.
CREATE TABLE location_checks (
    id         BIGSERIAL PRIMARY KEY,
    job_id     UUID NOT NULL REFERENCES jobs (id) ON DELETE CASCADE,
    visit_id   UUID NOT NULL REFERENCES visits (id) ON DELETE CASCADE,
    moment     VARCHAR(20) NOT NULL CHECK (moment IN ('SET_OFF', 'ARRIVE', 'CLIENT_NOT_AVAILABLE')),
    result     VARCHAR(10) NOT NULL CHECK (result IN ('OK', 'MISMATCH', 'MISSING')),
    distance_m INTEGER,
    limit_m    INTEGER NOT NULL,
    at         TIMESTAMPTZ NOT NULL,
    CHECK ((result = 'MISSING') = (distance_m IS NULL))
);
CREATE INDEX idx_location_checks_visit ON location_checks (visit_id, moment);

-- WORK_AREA: added by the provider when the phone gave no location (A-17).
ALTER TABLE job_photos ADD COLUMN kind VARCHAR(10) NOT NULL DEFAULT 'REQUEST' CHECK (kind IN ('REQUEST', 'WORK_AREA'));
