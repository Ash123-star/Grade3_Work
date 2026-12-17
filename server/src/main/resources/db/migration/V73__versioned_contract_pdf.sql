-- A converted file is attached to the immutable version, not the mutable employee record.
ALTER TABLE employee_contract_versions ADD COLUMN pdf_id text REFERENCES attachments(id);
UPDATE employee_contract_versions v SET pdf_id=f.id FROM attachments f
WHERE f.id=v.original_id AND f.content_type='application/pdf' AND f.storage_state='READY';
CREATE INDEX contract_pdf_lookup ON employee_contract_versions(pdf_id);
