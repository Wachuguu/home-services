-- One row per service. Clients only see the visible ones (A-19, A-26).
-- Prices are UNVERIFIED (A-14). Ranges, sizes and price types arrive in Group 3.
CREATE TABLE services (
    id          SERIAL PRIMARY KEY,
    name        VARCHAR(100) UNIQUE NOT NULL,
    description TEXT NOT NULL,
    icon_name   VARCHAR(50) NOT NULL,
    base_price  DECIMAL(10,2) NOT NULL CHECK (base_price >= 0),
    visible     BOOLEAN NOT NULL DEFAULT false,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

INSERT INTO services (name, description, icon_name, base_price, visible) VALUES
('House cleaning',       'Your whole home cleaned, priced by its size',       'cleaning',     1000, true),
('Cleaning help',        'Someone to clean, wash and tidy, paid by the hour', 'cleaning',      250, true),
-- Hidden until its licence rules are checked (A-26)
('Plumbing',             'Leaks, blockages, taps and toilets',                'plumbing',      300, false),
('Lawn care',            'Grass cutting, hedges and garden tidying',          'landscaping',  2000, false),
('TV mounting',          'TVs, shelves and fixtures put on the wall',         'mounting',      800, false),
('Electrical',           'Sockets, lights and electrical faults',             'electrical',   1800, false),
('Laundry',              'Washing, drying, ironing and folding',              'laundry',       500, false),
('Furniture assembly',   'Beds, tables and wardrobes put together',           'furniture',    1200, false),
('Moving',               'Moving home and carrying heavy things',             'moving',       3000, false),
('Carpentry',            'Doors, windows and wood repairs',                   'carpentry',    2500, false),
('House painting',       'Inside and outside painting',                       'painting',     2000, false),
('Appliance repair',     'Fridges, washing machines and microwaves',          'appliance',    1500, false),
('Roofing and gutters',  'Roof repairs and gutter cleaning',                  'roofing',      3500, false),
('Pest control',         'Insects, rats and fumigation',                      'pest_control', 2500, false);
