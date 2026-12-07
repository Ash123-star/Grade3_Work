ALTER TABLE task_labels ADD COLUMN customer_id text,
    ADD CONSTRAINT task_labels_customer_fk FOREIGN KEY (company_id, customer_id)
        REFERENCES customers(company_id, id) ON DELETE SET NULL (customer_id),
    ADD CONSTRAINT task_labels_customer_scope CHECK (customer_id IS NULL OR department_id IS NULL);
CREATE INDEX task_labels_customer_idx ON task_labels(company_id, customer_id, id)
    WHERE customer_id IS NOT NULL AND status='ACTIVE';
