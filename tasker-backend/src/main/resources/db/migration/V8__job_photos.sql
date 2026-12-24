-- Photos on a request. Encrypted, and cleaned of the place where they were taken (see CleanPhoto).
CREATE TABLE job_photos (
    id       UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    job_id   UUID NOT NULL REFERENCES jobs (id) ON DELETE CASCADE,
    content  BYTEA NOT NULL,
    added_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX idx_job_photos_job ON job_photos (job_id, added_at);
