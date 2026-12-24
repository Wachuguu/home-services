ALTER TABLE users ADD COLUMN approved_at TIMESTAMPTZ;

CREATE TABLE provider_applications (
    id           UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    provider_id  UUID NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    status       VARCHAR(20) NOT NULL CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED')),
    submitted_at TIMESTAMPTZ NOT NULL,
    decided_at   TIMESTAMPTZ,
    reason       TEXT,
    CHECK ((status = 'PENDING') = (decided_at IS NULL))
);
-- A provider has at most one application that waits or was approved.
CREATE UNIQUE INDEX one_open_application ON provider_applications (provider_id) WHERE status <> 'REJECTED';

CREATE TABLE application_referees (
    application_id UUID NOT NULL REFERENCES provider_applications (id) ON DELETE CASCADE,
    name           VARCHAR(100) NOT NULL,
    phone_number   VARCHAR(20) NOT NULL CHECK (phone_number ~ '^\+254[17][0-9]{8}$'),
    PRIMARY KEY (application_id, phone_number)
);

-- Encrypted by the server. Deleted 7 days after the decision.
CREATE TABLE application_files (
    provider_id UUID NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    kind        VARCHAR(20) NOT NULL CHECK (kind IN ('ID_FRONT', 'ID_BACK', 'SELFIE')),
    content     BYTEA NOT NULL,
    uploaded_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (provider_id, kind)
);

-- Who did what, and why. There is no link to users on purpose: a record must outlive an account.
CREATE TABLE admin_actions (
    id        BIGSERIAL PRIMARY KEY,
    admin_id  UUID NOT NULL,
    action    VARCHAR(40) NOT NULL,
    target_id UUID NOT NULL,
    reason    TEXT NOT NULL,
    at        TIMESTAMPTZ NOT NULL
);
CREATE INDEX idx_admin_actions_target ON admin_actions (target_id, at);

CREATE FUNCTION refuse_change() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'Rows in % cannot be changed or deleted', TG_TABLE_NAME;
END $$;
CREATE TRIGGER admin_actions_are_permanent BEFORE UPDATE OR DELETE OR TRUNCATE ON admin_actions
    FOR EACH STATEMENT EXECUTE FUNCTION refuse_change();
