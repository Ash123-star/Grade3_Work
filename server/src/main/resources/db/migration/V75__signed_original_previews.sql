-- Only the renderer creates a pair. Neither file is a batch intake item.
CREATE TABLE signed_original_previews (
    company_id text NOT NULL,
    employee_id text NOT NULL,
    original_id text PRIMARY KEY,
    pdf_id text NOT NULL UNIQUE CHECK (pdf_id<>original_id),
    FOREIGN KEY (company_id,employee_id) REFERENCES users(company_id,id),
    FOREIGN KEY (company_id,original_id) REFERENCES attachments(company_id,id),
    FOREIGN KEY (company_id,pdf_id) REFERENCES attachments(company_id,id)
);
