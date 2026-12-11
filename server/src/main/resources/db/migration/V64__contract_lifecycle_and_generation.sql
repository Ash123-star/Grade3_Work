ALTER TABLE employee_contracts ADD CONSTRAINT employee_contracts_company_id_unique UNIQUE(company_id,id);
ALTER TABLE employee_contract_drafts
    ADD COLUMN status text NOT NULL DEFAULT 'DRAFT' CHECK(status IN ('DRAFT','READY_TO_SIGN','SIGNED','ENDED','VOID')),
    ADD COLUMN term_type text,
    ADD COLUMN starts_on date,
    ADD COLUMN ends_on date,
    ADD COLUMN signed_on date,
    ADD COLUMN archive_id text;
ALTER TABLE employee_contract_draft_versions
    ADD COLUMN status text NOT NULL DEFAULT 'DRAFT',
    ADD COLUMN term_type text,
    ADD COLUMN starts_on date,
    ADD COLUMN ends_on date,
    ADD COLUMN signed_on date,
    ADD COLUMN archive_id text;
ALTER TABLE employee_contracts ALTER COLUMN ends_on DROP NOT NULL;
ALTER TABLE employee_contracts ADD COLUMN lifecycle_state text NOT NULL DEFAULT 'LEGACY'
    CHECK(lifecycle_state IN ('LEGACY','SIGNED','ENDED'));
ALTER TABLE employee_contract_drafts ADD FOREIGN KEY(company_id,archive_id) REFERENCES employee_contracts(company_id,id);
CREATE TABLE employee_contract_generations (
    company_id text NOT NULL, employee_id text NOT NULL, version integer NOT NULL,
    requested_by text NOT NULL, state text NOT NULL DEFAULT 'QUEUED' CHECK(state IN ('QUEUED','RUNNING','READY','FAILED')),
    lease text, updated_at timestamptz NOT NULL DEFAULT now(), error_code text,
    docx_id text, pdf_id text,
    PRIMARY KEY(company_id,employee_id,version),
    FOREIGN KEY(company_id,employee_id,version) REFERENCES employee_contract_draft_versions(company_id,employee_id,version),
    FOREIGN KEY(company_id,requested_by) REFERENCES users(company_id,id),
    FOREIGN KEY(company_id,docx_id) REFERENCES attachments(company_id,id),
    FOREIGN KEY(company_id,pdf_id) REFERENCES attachments(company_id,id),
    CHECK((state='READY')=(docx_id IS NOT NULL AND pdf_id IS NOT NULL))
);
CREATE INDEX employee_contract_generation_docx ON employee_contract_generations(docx_id) WHERE docx_id IS NOT NULL;
CREATE INDEX employee_contract_generation_pdf ON employee_contract_generations(pdf_id) WHERE pdf_id IS NOT NULL;
CREATE INDEX employee_contract_generation_queue ON employee_contract_generations(state,updated_at);
