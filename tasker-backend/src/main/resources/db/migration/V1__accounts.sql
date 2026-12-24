CREATE EXTENSION IF NOT EXISTS postgis;

CREATE TABLE users (
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    email             VARCHAR(255) UNIQUE NOT NULL,
    password_hash     VARCHAR(255) NOT NULL,
    full_name         VARCHAR(255) NOT NULL,
    phone_number      VARCHAR(20) UNIQUE NOT NULL,
    role              VARCHAR(20) NOT NULL CHECK (role IN ('CLIENT', 'PROVIDER', 'ADMIN')),
    profile_image_url TEXT,
    location          GEOGRAPHY(POINT, 4326),
    address           TEXT,
    is_available      BOOLEAN NOT NULL DEFAULT true,
    rating            DECIMAL(3,2) NOT NULL DEFAULT 0.00,
    total_reviews     INTEGER NOT NULL DEFAULT 0,
    fcm_token         VARCHAR(255),
    created_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at        TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_users_location ON users USING GIST (location);
CREATE INDEX idx_users_role ON users (role);
