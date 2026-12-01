CREATE TABLE commerce_import_previews (
    id text PRIMARY KEY, company_id text NOT NULL, actor_id text NOT NULL,
    filename varchar(255) NOT NULL, file_sha256 char(64) NOT NULL,
    rows jsonb NOT NULL, result jsonb,
    created_at timestamptz NOT NULL DEFAULT now(), expires_at timestamptz NOT NULL DEFAULT now()+interval '1 hour',
    FOREIGN KEY(company_id,actor_id) REFERENCES users(company_id,id)
);
CREATE INDEX commerce_preview_expiry_idx ON commerce_import_previews(expires_at) WHERE result IS NULL;
ALTER TABLE commerce_orders DROP CONSTRAINT commerce_orders_source_row_check;
ALTER TABLE commerce_orders ADD CHECK(source_row BETWEEN 1 AND 501);
