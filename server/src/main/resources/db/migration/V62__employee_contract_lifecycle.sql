-- Issue #130 D06: unsigned drafts gain a locked, versioned signing lifecycle.
-- Existing drafts stay editable; existing archives remain valid signed contracts.
ALTER TABLE employee_contract_drafts
    ADD COLUMN status text NOT NULL DEFAULT 'DRAFT'
        CHECK (status IN ('DRAFT','PENDING_SIGNATURE','SIGNED','TERMINATED')),
    ADD COLUMN title text CHECK (title IS NULL OR length(title) BETWEEN 1 AND 200),
    ADD COLUMN starts_on date,
    ADD COLUMN ends_on date,
    ADD COLUMN contract_id text UNIQUE REFERENCES employee_contracts(id),
    ADD COLUMN generated_version integer,
    ADD COLUMN docx_attachment_id text REFERENCES attachments(id),
    ADD COLUMN pdf_attachment_id text REFERENCES attachments(id),
    ADD COLUMN signed_attachment_id text REFERENCES attachments(id),
    ADD COLUMN submitted_at timestamptz,
    ADD COLUMN submitted_by text REFERENCES users(id),
    ADD COLUMN signed_at timestamptz,
    ADD COLUMN signed_by text REFERENCES users(id),
    ADD COLUMN terminated_at timestamptz,
    ADD COLUMN terminated_by text REFERENCES users(id),
    ADD COLUMN termination_reason text,
    ADD COLUMN termination_effective_on date,
    ADD COLUMN generation_attempts integer NOT NULL DEFAULT 0,
    ADD COLUMN last_generation_error text,
    ADD CONSTRAINT employee_contract_drafts_dates CHECK (ends_on IS NULL OR starts_on IS NULL OR ends_on >= starts_on),
    ADD CONSTRAINT employee_contract_drafts_lifecycle CHECK (
        status = 'DRAFT'
        OR (title IS NOT NULL AND starts_on IS NOT NULL AND ends_on IS NOT NULL
            AND generated_version IS NOT NULL
            AND docx_attachment_id IS NOT NULL AND pdf_attachment_id IS NOT NULL));

ALTER TABLE employee_contract_draft_versions
    ADD COLUMN title text,
    ADD COLUMN starts_on date,
    ADD COLUMN ends_on date,
    ADD COLUMN status text;

ALTER TABLE employee_contracts
    ADD COLUMN status text NOT NULL DEFAULT 'SIGNED' CHECK (status IN ('SIGNED','TERMINATED')),
    ADD COLUMN signed_on date,
    ADD COLUMN terminated_at timestamptz,
    ADD COLUMN termination_effective_on date,
    ADD COLUMN termination_reason text,
    ADD CONSTRAINT employee_contracts_termination CHECK (
        (status = 'SIGNED' AND terminated_at IS NULL AND termination_reason IS NULL AND termination_effective_on IS NULL)
        OR (status = 'TERMINATED' AND terminated_at IS NOT NULL AND termination_reason IS NOT NULL));

-- Expiry scans only see active signed contracts; terminated rows stay listed for audit.
CREATE INDEX employee_contracts_active_expiry ON employee_contracts(ends_on, company_id) WHERE status = 'SIGNED';
