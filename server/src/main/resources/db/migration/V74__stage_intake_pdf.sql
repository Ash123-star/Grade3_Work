ALTER TABLE hr_contract_intake_items ADD COLUMN pdf_id text,
    ADD FOREIGN KEY(company_id,pdf_id) REFERENCES attachments(company_id,id);
CREATE INDEX intake_pdf_reference ON hr_contract_intake_items(pdf_id) WHERE pdf_id IS NOT NULL;
