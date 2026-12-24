-- One phone number is one account, always written +254...
UPDATE users SET phone_number = '+254' || substr(phone_number, 2) WHERE phone_number ~ '^0[17][0-9]{8}$';
UPDATE users SET phone_number = '+' || phone_number WHERE phone_number ~ '^254[17][0-9]{8}$';

ALTER TABLE users
    ALTER COLUMN email DROP NOT NULL,
    ADD CONSTRAINT phone_is_kenyan_mobile CHECK (phone_number ~ '^\+254[17][0-9]{8}$'),
    ADD COLUMN status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'SUSPENDED')),
    ADD COLUMN phone_verified_at TIMESTAMPTZ,
    ADD COLUMN password_reset_at TIMESTAMPTZ,
    -- Admins only. The authenticator secret is encrypted. last_step stops one code being used twice.
    ADD COLUMN authenticator_secret TEXT,
    ADD COLUMN authenticator_last_step BIGINT NOT NULL DEFAULT 0;

CREATE TABLE sessions (
    id           UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id      UUID NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    created_at   TIMESTAMPTZ NOT NULL,
    last_used_at TIMESTAMPTZ NOT NULL,
    ended_at     TIMESTAMPTZ
);
CREATE INDEX idx_sessions_user ON sessions (user_id);

-- Each renewal key works once. Only a hash is stored.
CREATE TABLE refresh_tokens (
    token_hash VARCHAR(64) PRIMARY KEY,
    session_id UUID NOT NULL REFERENCES sessions (id) ON DELETE CASCADE,
    created_at TIMESTAMPTZ NOT NULL,
    used_at    TIMESTAMPTZ
);
CREATE INDEX idx_refresh_tokens_session ON refresh_tokens (session_id);

CREATE TABLE known_devices (
    user_id     UUID NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    device_hash VARCHAR(64) NOT NULL,
    first_seen  TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (user_id, device_hash)
);

-- SMS codes and the second step of a login. A code is stored as a keyed hash.
CREATE TABLE codes (
    id           UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id      UUID NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    purpose      VARCHAR(30) NOT NULL
                 CHECK (purpose IN ('VERIFY_PHONE', 'LOGIN', 'RESET_PASSWORD', 'AUTHENTICATOR', 'SET_UP_AUTHENTICATOR')),
    code_hash    VARCHAR(64),
    secret       TEXT,
    device_hash  VARCHAR(64),
    wrong_tries  INTEGER NOT NULL DEFAULT 0,
    created_at   TIMESTAMPTZ NOT NULL,
    expires_at   TIMESTAMPTZ NOT NULL,
    used_at      TIMESTAMPTZ
);
CREATE INDEX idx_codes_user ON codes (user_id, purpose);

-- What the limits count: wrong logins, SMS sent, and new accounts.
CREATE TABLE attempts (
    id      BIGSERIAL PRIMARY KEY,
    kind    VARCHAR(20) NOT NULL CHECK (kind IN ('WRONG_LOGIN', 'SMS', 'SIGN_UP')),
    phone   VARCHAR(20) NOT NULL,
    network VARCHAR(64) NOT NULL,
    device  VARCHAR(64),
    at      TIMESTAMPTZ NOT NULL,
    cleared BOOLEAN NOT NULL DEFAULT false
);
CREATE INDEX idx_attempts_phone ON attempts (kind, phone, at);
CREATE INDEX idx_attempts_network ON attempts (kind, network, at);
CREATE INDEX idx_attempts_device ON attempts (kind, device, at);
