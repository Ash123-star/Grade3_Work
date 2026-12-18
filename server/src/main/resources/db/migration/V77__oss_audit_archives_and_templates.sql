-- V77: Private OSS archive references for confirmed mall order sheets, customer import files,
-- and versioned company-confirmed HR labor contract templates.

ALTER TABLE member_import_batches
    ADD COLUMN attachment_id text,
    ADD FOREIGN KEY (company_id, attachment_id) REFERENCES attachments(company_id, id);
CREATE INDEX member_import_batches_attachment
    ON member_import_batches(attachment_id) WHERE attachment_id IS NOT NULL;

ALTER TABLE customer_import_batches
    ADD COLUMN attachment_id text,
    ADD FOREIGN KEY (company_id, attachment_id) REFERENCES attachments(company_id, id);
CREATE INDEX customer_import_batches_attachment
    ON customer_import_batches(attachment_id) WHERE attachment_id IS NOT NULL;

CREATE TABLE company_contract_templates (
    id text PRIMARY KEY,
    company_id text NOT NULL REFERENCES companies(id),
    attachment_id text NOT NULL,
    template_version text NOT NULL,
    source_note text NOT NULL DEFAULT '',
    active boolean NOT NULL DEFAULT true,
    created_by text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (company_id, created_by) REFERENCES users(company_id, id),
    FOREIGN KEY (company_id, attachment_id) REFERENCES attachments(company_id, id)
);
CREATE UNIQUE INDEX company_contract_templates_active
    ON company_contract_templates(company_id) WHERE active;
CREATE INDEX company_contract_templates_attachment
    ON company_contract_templates(attachment_id);

CREATE OR REPLACE VIEW hr_reserved_attachments AS
    SELECT id AS attachment_id FROM attachments WHERE contract_intake
    UNION ALL SELECT attachment_id FROM employee_contracts
    UNION ALL SELECT docx_attachment_id FROM employee_contract_drafts WHERE docx_attachment_id IS NOT NULL
    UNION ALL SELECT pdf_attachment_id FROM employee_contract_drafts WHERE pdf_attachment_id IS NOT NULL
    UNION ALL SELECT signed_attachment_id FROM employee_contract_drafts WHERE signed_attachment_id IS NOT NULL
    UNION ALL SELECT original_id FROM employee_contract_versions WHERE original_id IS NOT NULL
    UNION ALL SELECT pdf_id FROM employee_contract_versions WHERE pdf_id IS NOT NULL
    UNION ALL SELECT attachment_id FROM company_contract_templates;

CREATE OR REPLACE VIEW customer_bound_files AS
    SELECT attachment_id FROM customer_progress_attachments
    UNION ALL SELECT attachment_id FROM customer_progress_pending_attachments
    UNION ALL SELECT attachment_id FROM customer_participation_attachments
    UNION ALL SELECT attachment_id FROM member_import_batches WHERE attachment_id IS NOT NULL
    UNION ALL SELECT attachment_id FROM customer_import_batches WHERE attachment_id IS NOT NULL;
