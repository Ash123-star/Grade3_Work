-- Private uploads for existing employees are distinct from batch intake and generated drafts.
ALTER TABLE attachments ADD COLUMN signed_for text,
    ADD FOREIGN KEY(company_id,signed_for) REFERENCES users(company_id,id),
    ADD CHECK (signed_for IS NULL OR (contract_intake AND content_type='application/pdf'));

-- Preserve actual references only; do not infer originals for missing historical snapshots.
ALTER TABLE employee_contract_versions ADD COLUMN original_id text REFERENCES attachments(id);
UPDATE employee_contract_versions v SET original_id=f.id
FROM employee_contracts c JOIN attachments f ON f.company_id=c.company_id
WHERE c.id=v.contract_id AND f.id=v.snapshot->>'attachment_id';
CREATE INDEX contract_original_lookup ON employee_contract_versions(original_id);
CREATE OR REPLACE VIEW hr_reserved_attachments AS
    SELECT id AS attachment_id FROM attachments WHERE contract_intake
    UNION ALL SELECT attachment_id FROM employee_contracts
    UNION ALL SELECT docx_attachment_id FROM employee_contract_drafts WHERE docx_attachment_id IS NOT NULL
    UNION ALL SELECT pdf_attachment_id FROM employee_contract_drafts WHERE pdf_attachment_id IS NOT NULL
    UNION ALL SELECT signed_attachment_id FROM employee_contract_drafts WHERE signed_attachment_id IS NOT NULL
    UNION ALL SELECT original_id FROM employee_contract_versions WHERE original_id IS NOT NULL;
