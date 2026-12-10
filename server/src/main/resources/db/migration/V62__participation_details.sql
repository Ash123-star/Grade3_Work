ALTER TABLE offline_deliveries ADD COLUMN location text NOT NULL DEFAULT '' CHECK (length(location)<=500),
    ADD COLUMN outcome text NOT NULL DEFAULT '' CHECK (length(outcome)<=4000);
CREATE TABLE customer_participation_attachments (
    company_id text NOT NULL, customer_id text NOT NULL, delivery_id text NOT NULL, attachment_id text NOT NULL UNIQUE,
    PRIMARY KEY (company_id,delivery_id,attachment_id),
    FOREIGN KEY (company_id,customer_id,delivery_id) REFERENCES offline_deliveries(company_id,customer_id,id),
    FOREIGN KEY (company_id,attachment_id) REFERENCES attachments(company_id,id)
);
