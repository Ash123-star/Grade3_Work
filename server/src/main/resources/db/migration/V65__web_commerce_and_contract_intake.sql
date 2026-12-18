-- V59: check1 governs sources; check2 protects reversals and must remain.
ALTER TABLE member_value_entries
    DROP CONSTRAINT member_value_entries_balance_before_check,
    DROP CONSTRAINT member_value_entries_balance_after_check,
    DROP CONSTRAINT member_value_entries_check1,
    ADD COLUMN commerce_import_id text,
    ADD FOREIGN KEY (company_id,commerce_import_id) REFERENCES commerce_imports(company_id,id),
    ADD CONSTRAINT member_value_entries_source_origin_check CHECK (
        (kind='OPENING_USED' AND source_id IS NOT NULL AND commerce_import_id IS NULL)
        OR (kind='CREDIT' AND num_nonnulls(source_id,commerce_import_id)=1)
        OR (kind IN ('DEBIT','REVERSAL') AND num_nonnulls(source_id,commerce_import_id)=0)
    );
CREATE INDEX idx_mve_customer_business ON member_value_entries
    (company_id,customer_id,business_at DESC,created_at DESC) WHERE kind IN ('DEBIT','OPENING_USED','REVERSAL');
ALTER TABLE commerce_import_previews ADD COLUMN summary jsonb,
    ALTER COLUMN expires_at SET DEFAULT now()+interval '30 minutes';
UPDATE commerce_import_previews SET expires_at=now() WHERE result IS NULL;

-- Mark originals before the OSS write, including interrupted uploads.
ALTER TABLE attachments ADD COLUMN contract_intake boolean NOT NULL DEFAULT false;
-- Check this after acquiring the attachment lock, so a concurrent archive is visible.
CREATE VIEW hr_reserved_attachments AS
    SELECT id AS attachment_id FROM attachments WHERE contract_intake
    UNION ALL SELECT attachment_id FROM employee_contracts
    UNION ALL SELECT docx_attachment_id FROM employee_contract_drafts WHERE docx_attachment_id IS NOT NULL
    UNION ALL SELECT pdf_attachment_id FROM employee_contract_drafts WHERE pdf_attachment_id IS NOT NULL
    UNION ALL SELECT signed_attachment_id FROM employee_contract_drafts WHERE signed_attachment_id IS NOT NULL;

CREATE TABLE hr_contract_intake_batches (
    id text PRIMARY KEY, company_id text NOT NULL REFERENCES companies(id), actor_id text NOT NULL,
    status text NOT NULL DEFAULT 'QUEUED' CHECK(status IN ('QUEUED','PARSING','REVIEW_READY','EMPTY','COMMITTED','FAILED')),
    total_files integer NOT NULL CHECK(total_files BETWEEN 1 AND 20),
    processed_files integer NOT NULL DEFAULT 0, valid_count integer NOT NULL DEFAULT 0,
    ignored_count integer NOT NULL DEFAULT 0, failed_count integer NOT NULL DEFAULT 0,
    created_at timestamptz NOT NULL DEFAULT now(), updated_at timestamptz NOT NULL DEFAULT now(),
    expires_at timestamptz NOT NULL DEFAULT now()+interval '24 hours',
    UNIQUE(company_id,id), FOREIGN KEY(company_id,actor_id) REFERENCES users(company_id,id)
);
CREATE INDEX idx_contract_intake_batch_company ON hr_contract_intake_batches(company_id,actor_id,created_at DESC);
CREATE INDEX idx_contract_intake_expiry ON hr_contract_intake_batches(expires_at);
CREATE TABLE hr_contract_intake_items (
    id text PRIMARY KEY, batch_id text NOT NULL, company_id text NOT NULL, seq_no integer NOT NULL,
    attachment_id text NOT NULL UNIQUE, filename text NOT NULL,
    detected_type text NOT NULL CHECK(detected_type IN ('IMAGE','PDF','DOCX')), file_hash text NOT NULL,
    status text NOT NULL DEFAULT 'QUEUED' CHECK(status IN ('QUEUED','PARSING','VALID','IGNORED','FAILED','COMMITTED')),
    document_category text, reject_reason text, ocr_excerpt text, avg_confidence numeric(5,2),
    extracted_fields jsonb NOT NULL DEFAULT '{}', edited_fields jsonb, evidences jsonb NOT NULL DEFAULT '{}',
    warnings jsonb NOT NULL DEFAULT '[]', match_action text CHECK(match_action IN ('CREATE_NEW','ATTACH_EXISTING')),
    matched_employee_id text, selected boolean NOT NULL DEFAULT false,
    committed_employee_id text, committed_contract_id text REFERENCES employee_contracts(id),
    version integer NOT NULL DEFAULT 1, created_at timestamptz NOT NULL DEFAULT now(), updated_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE(batch_id,seq_no),
    FOREIGN KEY(company_id,batch_id) REFERENCES hr_contract_intake_batches(company_id,id) ON DELETE CASCADE,
    FOREIGN KEY(company_id,attachment_id) REFERENCES attachments(company_id,id),
    FOREIGN KEY(company_id,matched_employee_id) REFERENCES users(company_id,id),
    FOREIGN KEY(company_id,committed_employee_id) REFERENCES users(company_id,id)
);
