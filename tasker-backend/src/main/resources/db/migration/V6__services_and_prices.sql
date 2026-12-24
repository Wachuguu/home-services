-- Every price and range here is UNVERIFIED (A-14): check them with providers before opening.
ALTER TABLE services
    ADD COLUMN pricing_type VARCHAR(10) NOT NULL DEFAULT 'QUOTE' CHECK (pricing_type IN ('FIXED', 'HOURLY', 'QUOTE')),
    -- Per hour for HOURLY, call-out fee for QUOTE. FIXED services have a range for each size instead.
    ADD COLUMN min_kes INTEGER,
    ADD COLUMN max_kes INTEGER;
UPDATE services SET pricing_type = 'FIXED' WHERE name = 'House cleaning';
UPDATE services SET pricing_type = 'HOURLY', min_kes = 250, max_kes = 600 WHERE name = 'Cleaning help';
UPDATE services SET min_kes = 300, max_kes = 1500 WHERE pricing_type = 'QUOTE';
ALTER TABLE services
    ALTER COLUMN pricing_type DROP DEFAULT,
    DROP COLUMN base_price,
    ADD CONSTRAINT price_range CHECK (min_kes > 0 AND max_kes >= min_kes),
    ADD CONSTRAINT range_when_visible CHECK (NOT visible OR pricing_type = 'FIXED' OR (min_kes IS NOT NULL AND max_kes IS NOT NULL));

CREATE TABLE service_sizes (
    id             SERIAL PRIMARY KEY,
    service_id     INTEGER NOT NULL REFERENCES services (id) ON DELETE CASCADE,
    name           VARCHAR(60) NOT NULL,
    min_kes        INTEGER NOT NULL CHECK (min_kes > 0),
    max_kes        INTEGER NOT NULL,
    expected_hours INTEGER NOT NULL CHECK (expected_hours BETWEEN 1 AND 12),
    active         BOOLEAN NOT NULL DEFAULT true,
    UNIQUE (service_id, name),
    UNIQUE (service_id, id),
    CHECK (max_kes >= min_kes)
);
INSERT INTO service_sizes (service_id, name, min_kes, max_kes, expected_hours)
SELECT s.id, v.name, v.low, v.high, v.hours FROM services s,
    (VALUES ('Bedsitter', 1000, 2500, 2), ('1 bedroom', 1500, 4200, 3), ('2 bedrooms', 3000, 6500, 4), ('3 bedrooms', 5000, 8000, 5))
        AS v (name, low, high, hours)
WHERE s.name = 'House cleaning' ORDER BY v.hours;

-- Asked by the client's form, or picked by the provider. There is no free chat (A-21).
CREATE TABLE service_questions (
    id         SERIAL PRIMARY KEY,
    service_id INTEGER REFERENCES services (id) ON DELETE CASCADE, -- empty: for every service
    asked_by   VARCHAR(10) NOT NULL CHECK (asked_by IN ('FORM', 'PROVIDER')),
    text       VARCHAR(200) NOT NULL,
    choices    TEXT[],
    active     BOOLEAN NOT NULL DEFAULT true
);
INSERT INTO service_questions (service_id, asked_by, text, choices)
SELECT s.id, 'FORM', v.text, v.choices FROM services s JOIN (VALUES
    (1, 'Plumbing', 'What is leaking or blocked?', NULL),
    (2, 'Plumbing', 'Is the water turned off?', ARRAY['Yes', 'No', 'I don''t know']),
    (3, 'Plumbing', 'Which floor is it on?', ARRAY['Ground floor', '1st floor', '2nd floor', '3rd floor or higher'])
) AS v (place, service, text, choices) ON v.service = s.name ORDER BY v.place;
INSERT INTO service_questions (service_id, asked_by, text, choices) VALUES
    (NULL, 'PROVIDER', 'Please add a clearer photo.', NULL),
    (NULL, 'PROVIDER', 'Is there running water?', ARRAY['Yes', 'No']),
    (NULL, 'PROVIDER', 'Is there electricity?', ARRAY['Yes', 'No']),
    (NULL, 'PROVIDER', 'Do you have cleaning products and tools?', ARRAY['Yes', 'No', 'Some']),
    (NULL, 'PROVIDER', 'Are there pets at home?', ARRAY['Yes', 'No']),
    (NULL, 'PROVIDER', 'Please describe the work in more detail.', NULL);

-- The 5 km is a guess (A-20 names the town only). An admin can change it.
CREATE TABLE areas (
    id       SERIAL PRIMARY KEY,
    name     VARCHAR(80) NOT NULL UNIQUE,
    center   GEOGRAPHY(POINT, 4326) NOT NULL,
    radius_m INTEGER NOT NULL CHECK (radius_m BETWEEN 500 AND 50000),
    active   BOOLEAN NOT NULL DEFAULT true
);
INSERT INTO areas (name, center, radius_m) VALUES
    ('Ongata Rongai', ST_SetSRID(ST_MakePoint(36.7620, -1.3958), 4326)::geography, 5000);

-- One price for each size, hour or call-out.
CREATE TABLE provider_prices (
    provider_id UUID NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    service_id  INTEGER NOT NULL REFERENCES services (id) ON DELETE CASCADE,
    size_id     INTEGER,
    price_kes   INTEGER NOT NULL CHECK (price_kes > 0),
    FOREIGN KEY (service_id, size_id) REFERENCES service_sizes (service_id, id) ON DELETE CASCADE,
    UNIQUE NULLS NOT DISTINCT (provider_id, service_id, size_id)
);
CREATE INDEX idx_provider_prices_service ON provider_prices (service_id, size_id);
DROP TABLE provider_skills;

-- The prices clients may see today: approved, active, available, and inside the current range.
CREATE VIEW offers AS
SELECT p.provider_id, p.service_id, p.size_id, p.price_kes
FROM provider_prices p
JOIN users u ON u.id = p.provider_id AND u.role = 'PROVIDER' AND u.status = 'ACTIVE' AND u.is_available
    AND u.phone_verified_at IS NOT NULL AND u.approved_at IS NOT NULL
JOIN services s ON s.id = p.service_id AND s.visible
LEFT JOIN service_sizes z ON z.id = p.size_id
WHERE CASE WHEN s.pricing_type = 'FIXED' THEN z.active AND p.price_kes BETWEEN z.min_kes AND z.max_kes
           ELSE p.size_id IS NULL AND p.price_kes BETWEEN s.min_kes AND s.max_kes END;

-- The numbers an admin can change, from "Proposed values" in docs/DECISIONS.md.
CREATE TABLE settings (
    key            VARCHAR(60) PRIMARY KEY,
    description    TEXT NOT NULL,
    value          INTEGER NOT NULL,
    starting_value INTEGER NOT NULL,
    lowest         INTEGER NOT NULL,
    highest        INTEGER NOT NULL,
    CHECK (value BETWEEN lowest AND highest)
);
INSERT INTO settings (key, description, value, starting_value, lowest, highest)
SELECT key, description, v, v, (v + 1) / 2, v * 2 FROM (VALUES
    ('answer_minutes',                 'Provider answers a request, minutes', 60),
    ('pay_minutes',                    'Client pays after the provider accepts, minutes', 30),
    ('no_show_after_minutes',          'Client can report a no-show this long after the booked time, minutes', 30),
    ('set_off_before_minutes',         'Provider can set off this long before the booked time, minutes', 90),
    ('client_absent_wait_minutes',     'Wait before reporting that the client is not there, minutes', 15),
    ('client_absent_answer_hours',     'Client can answer that report, hours', 24),
    ('nobody_arrived_queue_hours',     'Nobody arrived: admin queue after, hours', 2),
    ('nobody_arrived_refund_hours',    'Nobody arrived: full refund after, hours', 24),
    ('no_quote_queue_hours',           'No quote after arriving: admin queue after, hours', 2),
    ('quote_answer_minutes',           'Client answers and pays a quote, minutes', 60),
    ('change_pay_minutes',             'Client pays for an approved change, minutes', 30),
    ('more_work_minutes',              '"I have more work" after finishing, minutes', 10),
    ('unfinished_queue_hours',         'Work never marked finished: admin queue after, hours', 24),
    ('admin_decision_hours',           'Admin decides a case, hours', 24),
    ('admin_warning_hours',            'Admin is warned before a deadline, hours', 4),
    ('inactive_request_days',          'Unpaid request without activity is cancelled after, days', 7),
    ('payout_after_hours',             'Automatic payout after finishing, hours', 48),
    ('payout_reminder_hours',          'Extra reminder when the wait becomes 72 hours, hours', 64),
    ('payout_number_hold_hours',       'Payouts wait after a new payout number, hours', 72),
    ('review_days',                    'Client can rate the job, days', 14),
    ('contact_days',                   'Contact stays open after completion, days', 7),
    ('id_photo_days',                  'ID photos are deleted after the decision, days', 7),
    ('location_days',                  'Exact locations are deleted after, days', 90),
    ('late_cancel_kes',                'Late cancellation fee, KES', 300),
    ('late_cancel_percent',            'Late cancellation fee at most, percent of the price', 30),
    ('highest_labour_kes',             'Highest labour quote, KES', 20000),
    ('second_admin_kes',               'Admin decisions above this need a second admin, KES', 3000),
    ('arrival_distance_m',             'Location mismatch at the door, metres', 1000),
    ('set_off_distance_m',             'Location mismatch when setting off, metres', 25000),
    ('declined_quotes_percent',        'High rate of declined quotes, percent', 50),
    ('fast_fixed_percent',             'Unusually fast, fixed: under this percent of the expected time', 33),
    ('fast_hourly_unused_percent',     'Unusually fast, hourly: more than this percent unused', 25),
    ('fast_quote_labour_minutes',      'Unusually fast, quote: labour under, minutes', 20),
    ('fast_quote_visit_minutes',       'Unusually fast, quote: arrival to quote under, minutes', 5),
    ('early_finish_minutes',           'Finishing early counts from, minutes left', 30),
    ('early_finish_times',             'Often finishes early: times in the last 10 hourly jobs', 3),
    ('cancel_after_contact_times',     'Cancellations after contact: times in the last 10 bookings', 3),
    ('withdrawals_in_30_days',         'Withdrew or did not come: times in 30 days', 3),
    ('wrong_start_codes',              'Wrong start codes before an admin must unlock', 5),
    ('shortest_booking_hours',         'Shortest hourly booking, hours', 2),
    ('longest_booking_hours',          'Longest hourly booking with extra hours, hours', 8),
    ('new_provider_jobs',              'Jobs before a provider stops counting as new', 3)
) AS s (key, description, v);
INSERT INTO settings VALUES ('commission_percent', 'Our commission on new jobs, percent', 10, 10, 0, 20);

CREATE TABLE setting_changes (
    id        BIGSERIAL PRIMARY KEY,
    key       VARCHAR(60) NOT NULL,
    old_value INTEGER NOT NULL,
    new_value INTEGER NOT NULL,
    admin_id  UUID NOT NULL,
    reason    TEXT NOT NULL,
    at        TIMESTAMPTZ NOT NULL
);
CREATE TRIGGER setting_changes_are_permanent BEFORE UPDATE OR DELETE OR TRUNCATE ON setting_changes
    FOR EACH STATEMENT EXECUTE FUNCTION refuse_change();
