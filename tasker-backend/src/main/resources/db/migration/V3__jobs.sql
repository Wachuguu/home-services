-- The job tables as today's code uses them. Groups 3 to 6 replace them step by step.
CREATE TABLE provider_skills (
    id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    provider_id      UUID NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    category_id      INTEGER NOT NULL REFERENCES services (id),
    experience_years INTEGER NOT NULL DEFAULT 0,
    hourly_rate      DECIMAL(10,2),
    verified         BOOLEAN NOT NULL DEFAULT false,
    created_at       TIMESTAMPTZ DEFAULT now(),
    UNIQUE (provider_id, category_id)
);

CREATE TABLE jobs (
    id             UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    client_id      UUID NOT NULL REFERENCES users (id),
    provider_id    UUID REFERENCES users (id),
    category_id    INTEGER NOT NULL REFERENCES services (id),
    title          VARCHAR(255) NOT NULL,
    description    TEXT,
    status         VARCHAR(20) NOT NULL DEFAULT 'REQUESTED'
                   CHECK (status IN ('REQUESTED', 'MATCHED', 'IN_PROGRESS', 'COMPLETED', 'CANCELLED')),
    location       GEOGRAPHY(POINT, 4326),
    address        TEXT,
    scheduled_at   TIMESTAMPTZ,
    started_at     TIMESTAMPTZ,
    completed_at   TIMESTAMPTZ,
    estimated_cost DECIMAL(10,2),
    final_cost     DECIMAL(10,2),
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at     TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE payments (
    id                        UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    job_id                    UUID NOT NULL REFERENCES jobs (id),
    client_id                 UUID NOT NULL REFERENCES users (id),
    provider_id               UUID REFERENCES users (id),
    amount                    DECIMAL(10,2) NOT NULL,
    mpesa_checkout_request_id VARCHAR(100) UNIQUE,
    mpesa_receipt_number      VARCHAR(50),
    status                    VARCHAR(20) NOT NULL DEFAULT 'PENDING'
                              CHECK (status IN ('PENDING', 'HELD', 'RELEASED', 'REFUNDED', 'FAILED')),
    escrow_held_at            TIMESTAMPTZ,
    released_at               TIMESTAMPTZ,
    created_at                TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at                TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE reviews (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    job_id      UUID NOT NULL UNIQUE REFERENCES jobs (id),
    reviewer_id UUID NOT NULL REFERENCES users (id),
    reviewee_id UUID NOT NULL REFERENCES users (id),
    rating      INTEGER NOT NULL CHECK (rating BETWEEN 1 AND 5),
    comment     TEXT,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_provider_skills_category ON provider_skills (category_id);
CREATE INDEX idx_jobs_client ON jobs (client_id);
CREATE INDEX idx_jobs_provider ON jobs (provider_id);
CREATE INDEX idx_payments_job ON payments (job_id);
