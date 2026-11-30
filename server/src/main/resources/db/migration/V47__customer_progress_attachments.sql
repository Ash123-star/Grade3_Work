ALTER TABLE customer_progress ADD CONSTRAINT customer_progress_company_id_unique UNIQUE(company_id,id);
CREATE TABLE customer_progress_attachments (
    company_id text NOT NULL,
    progress_id text NOT NULL,
    attachment_id text NOT NULL UNIQUE,
    created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY(company_id,progress_id,attachment_id),
    FOREIGN KEY(company_id,progress_id) REFERENCES customer_progress(company_id,id) ON DELETE CASCADE,
    FOREIGN KEY(company_id,attachment_id) REFERENCES attachments(company_id,id)
);
