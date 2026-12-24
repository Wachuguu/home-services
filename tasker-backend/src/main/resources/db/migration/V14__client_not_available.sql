-- "Client not available": the provider is there and the client is not. It ends with its visit.
CREATE TABLE absence_reports (
    visit_id       UUID PRIMARY KEY REFERENCES visits (id) ON DELETE CASCADE,
    opened_at      TIMESTAMPTZ NOT NULL,
    -- The app can show that "Call client" was tapped. It cannot prove that a call took place.
    call_tapped_at TIMESTAMPTZ,
    submitted_at   TIMESTAMPTZ,
    answer         VARCHAR(1000),
    answered_at    TIMESTAMPTZ
);
ALTER TABLE cases DROP CONSTRAINT cases_kind_check,
    ADD CONSTRAINT cases_kind_check CHECK (kind IN ('LATE_FEE', 'NOBODY_ARRIVED', 'CLIENT_ABSENT')),
    DROP CONSTRAINT cases_outcome_check,
    ADD CONSTRAINT cases_outcome_check CHECK (outcome IN ('AWARD', 'REFUND', 'REBOOK'));
