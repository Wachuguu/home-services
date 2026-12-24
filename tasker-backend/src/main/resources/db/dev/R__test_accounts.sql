-- Test accounts for development only. This folder is never used by the finished server.
-- Every password is: password123
-- This file runs again whenever it changes, so every statement can be repeated safely.
INSERT INTO users (email, password_hash, full_name, phone_number, role, location, address, is_available)
SELECT a.email, '$2a$10$QfvcHDn08CLwyCcvALvAmOYx2iHcAw/1KmVDoryeKN/8/hPzlrCdq', a.full_name, a.phone, a.role,
       CASE WHEN a.lng IS NULL THEN NULL ELSE ST_SetSRID(ST_MakePoint(a.lng, a.lat), 4326)::geography END,
       CASE WHEN a.lng IS NULL THEN NULL ELSE 'Ongata Rongai, Kajiado' END, a.available
FROM (VALUES
    ('client1@test.com', 'Alice Client', '+254711111111', 'CLIENT', 36.762, -1.3958, true),
    ('client2@test.com', 'Bob Client', '+254722222222', 'CLIENT', 36.763, -1.396, true),
    ('client3@test.com', 'Charlie Client', '+254733333333', 'CLIENT', 36.761, -1.395, true),
    ('dan@test.com', 'Dan Provider', '+254744444444', 'PROVIDER', 36.7625, -1.3955, true),
    ('eve@test.com', 'Eve Provider', '+254755555555', 'PROVIDER', 36.764, -1.397, true),
    ('frank@test.com', 'Frank Provider', '+254766666666', 'PROVIDER', 36.76, -1.394, true),
    ('grace@test.com', 'Grace Provider', '+254777777777', 'PROVIDER', 36.765, -1.398, true),
    ('hassan@test.com', 'Hassan Provider', '+254788888888', 'PROVIDER', 36.7615, -1.3965, true),
    ('irene@test.com', 'Irene Provider', '+254799999999', 'PROVIDER', 36.7635, -1.3945, false),
    ('admin@test.com', 'Admin User', '+254700000000', 'ADMIN', NULL::float8, NULL::float8, false)
) AS a (email, full_name, phone, role, lng, lat, available)
ON CONFLICT (email) DO NOTHING;

INSERT INTO provider_skills (provider_id, category_id, experience_years, hourly_rate, verified)
SELECT u.id, s.id, k.years, k.rate, true
FROM (VALUES
    ('dan@test.com', 'House cleaning', 5, 1500),
    ('dan@test.com', 'Plumbing', 5, 500),
    ('eve@test.com', 'House cleaning', 3, 1200),
    ('eve@test.com', 'Cleaning help', 3, 300),
    ('frank@test.com', 'House cleaning', 6, 1800),
    ('frank@test.com', 'TV mounting', 6, 1000),
    ('grace@test.com', 'House cleaning', 8, 2000),
    ('grace@test.com', 'Cleaning help', 5, 400),
    ('hassan@test.com', 'Cleaning help', 4, 350),
    ('hassan@test.com', 'Plumbing', 7, 800),
    ('irene@test.com', 'House cleaning', 12, 1600)
) AS k (email, service, years, rate)
JOIN users u ON u.email = k.email
JOIN services s ON s.name = k.service
ON CONFLICT (provider_id, category_id) DO NOTHING;

-- Verified, so that you can book at once. Sign up with a new number to see the SMS code step.
UPDATE users SET approved_at = now() WHERE email LIKE '%@test.com' AND role = 'PROVIDER' AND approved_at IS NULL;
UPDATE users SET phone_verified_at = now() WHERE email LIKE '%@test.com' AND phone_verified_at IS NULL;
