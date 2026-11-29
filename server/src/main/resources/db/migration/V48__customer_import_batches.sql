CREATE TABLE customer_import_batches (
    id text PRIMARY KEY,
    company_id text NOT NULL,
    actor_id text NOT NULL,
    filename varchar(200) NOT NULL,
    rows jsonb NOT NULL,
    result jsonb,
    created_at timestamptz NOT NULL DEFAULT now(),
    expires_at timestamptz NOT NULL DEFAULT now()+interval '1 hour',
    FOREIGN KEY(company_id,actor_id) REFERENCES users(company_id,id)
);
CREATE INDEX customer_import_expiry_idx ON customer_import_batches(company_id,expires_at) WHERE result IS NULL;
