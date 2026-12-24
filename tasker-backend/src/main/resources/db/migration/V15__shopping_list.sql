-- What the client buys. No prices: it never costs anything in the app (A-05).
CREATE TABLE shopping_items (
    id       UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    job_id   UUID NOT NULL REFERENCES jobs (id) ON DELETE CASCADE,
    position INTEGER NOT NULL,
    name     VARCHAR(100) NOT NULL,
    quantity VARCHAR(40) NOT NULL,
    bought   BOOLEAN NOT NULL DEFAULT false
);
CREATE INDEX idx_shopping_items_job ON shopping_items (job_id, position);
