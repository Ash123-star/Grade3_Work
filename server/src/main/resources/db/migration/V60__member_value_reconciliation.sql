-- Old snapshots remain evidence only. Never infer an amount from an unreviewed source.
ALTER TABLE member_value_sources
    ADD COLUMN reported_used numeric(20,2) CHECK (reported_used >= 0),
    ADD COLUMN ingest_sequence bigint GENERATED ALWAYS AS IDENTITY;
CREATE INDEX member_value_latest_source ON member_value_sources(company_id,customer_id,ingest_sequence DESC);

CREATE TABLE member_value_reconciliations (
    company_id text NOT NULL, customer_id text NOT NULL, entry_id text PRIMARY KEY,
    source_id text NOT NULL, evidence_ref text NOT NULL, reason text NOT NULL,
    UNIQUE(company_id,evidence_ref),
    FOREIGN KEY (company_id,customer_id,entry_id) REFERENCES member_value_entries(company_id,customer_id,id),
    FOREIGN KEY (company_id,customer_id,source_id) REFERENCES member_value_sources(company_id,customer_id,id)
);
