-- Who looked at a phone number or an exact address (A-21). Kept as evidence, so without foreign keys.
CREATE TABLE contact_views (
    id        BIGSERIAL PRIMARY KEY,
    job_id    UUID NOT NULL,
    person_id UUID NOT NULL,
    role      VARCHAR(10) NOT NULL,
    at        TIMESTAMPTZ NOT NULL
);
CREATE INDEX idx_contact_views_job ON contact_views (job_id);
CREATE TRIGGER contact_views_are_permanent BEFORE UPDATE OR DELETE OR TRUNCATE ON contact_views
    FOR EACH STATEMENT EXECUTE FUNCTION refuse_change();

-- AWAITING_CONFIRMATION did not fit.
ALTER TABLE jobs ALTER COLUMN status TYPE VARCHAR(30);
