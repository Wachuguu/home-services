-- Only for the demo. These people are made up, and nobody can log in as them: "!" is not a password.
CREATE TABLE IF NOT EXISTS demo_visitors (
    user_id UUID PRIMARY KEY REFERENCES users (id) ON DELETE CASCADE
);

INSERT INTO users (password_hash, full_name, phone_number, role, location, is_available, approved_at, phone_verified_at)
SELECT '!', p.name, p.phone, p.role, ST_SetSRID(ST_MakePoint(36.762 + p.away, -1.3958), 4326)::geography, true,
       CASE WHEN p.role = 'PROVIDER' THEN now() END, now()
FROM (VALUES
    ('Grace Achieng', '+254199000001', 'PROVIDER', 0.004), ('Peter Mutua', '+254199000002', 'PROVIDER', 0.011),
    ('Halima Noor', '+254199000003', 'PROVIDER', 0.019), ('Brian Kiprop', '+254199000004', 'PROVIDER', 0.027),
    ('Amina Yusuf', '+254199000005', 'CLIENT', 0.0), ('John Mwangi', '+254199000006', 'CLIENT', 0.0), ('Njeri Wambui', '+254199000007', 'CLIENT', 0.0)
) AS p (name, phone, role, away)
ON CONFLICT (phone_number) DO NOTHING;

INSERT INTO provider_prices (provider_id, service_id, size_id, price_kes)
SELECT u.id, s.id, z.id, round((z.min_kes + (z.max_kes - z.min_kes) * (0.2 + 0.18 * right(u.phone_number, 1)::int))::numeric, -2)::int
FROM users u CROSS JOIN services s JOIN service_sizes z ON z.service_id = s.id
WHERE u.phone_number LIKE '+254199000%' AND u.role = 'PROVIDER' AND s.pricing_type = 'FIXED' AND s.visible
ON CONFLICT DO NOTHING;

INSERT INTO provider_prices (provider_id, service_id, size_id, price_kes)
SELECT u.id, s.id, NULL, round((s.min_kes + (s.max_kes - s.min_kes) * (0.2 + 0.18 * right(u.phone_number, 1)::int))::numeric, -1)::int
FROM users u CROSS JOIN services s
WHERE u.phone_number LIKE '+254199000%' AND u.role = 'PROVIDER' AND s.pricing_type = 'HOURLY' AND s.visible
ON CONFLICT DO NOTHING;

-- A visitor who tries as a worker is never shown to another visitor.
-- Only the pretend client who is about to ask that worker sees them, inside one transaction.
CREATE OR REPLACE VIEW offers AS
SELECT p.provider_id, p.service_id, p.size_id, p.price_kes
FROM provider_prices p
JOIN users u ON u.id = p.provider_id AND u.role = 'PROVIDER' AND u.status = 'ACTIVE' AND u.is_available
    AND u.phone_verified_at IS NOT NULL AND u.approved_at IS NOT NULL
JOIN services s ON s.id = p.service_id AND s.visible
LEFT JOIN service_sizes z ON z.id = p.size_id
WHERE CASE WHEN s.pricing_type = 'FIXED' THEN z.active AND p.price_kes BETWEEN z.min_kes AND z.max_kes
           ELSE p.size_id IS NULL AND p.price_kes BETWEEN s.min_kes AND s.max_kes END
  AND (p.provider_id::text = current_setting('demo.worker', true)
       OR NOT EXISTS (SELECT 1 FROM demo_visitors v WHERE v.user_id = p.provider_id));
