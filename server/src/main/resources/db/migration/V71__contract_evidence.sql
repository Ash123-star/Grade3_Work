-- No employee or original is created for a pre-employment draft.
CREATE TABLE unsigned_contract_hashes (
    company_id text NOT NULL REFERENCES companies(id), file_hash text NOT NULL,
    template_version text NOT NULL, created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY(company_id,file_hash)
);
ALTER TABLE employee_contracts ADD COLUMN proof_type text
    CHECK(proof_type IN ('EMPLOYMENT_CONTRACT','FOUNDER_APPOINTMENT'));
CREATE INDEX contract_match_file ON attachments(company_id,file_hash) WHERE file_hash IS NOT NULL;
