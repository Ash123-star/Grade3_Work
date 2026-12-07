ALTER TABLE offline_deliveries ADD UNIQUE(company_id,customer_id,id);
ALTER TABLE offline_deliveries ADD COLUMN customer_scoped boolean NOT NULL DEFAULT false;

-- Money-only and name-only grants do not grant participation detail.
CREATE VIEW customer_participation_readers AS
    SELECT DISTINCT company_id,customer_id,recipient_id FROM effective_customer_grants
    WHERE (resource LIKE 'field:%' AND resource <> 'field:name')
       OR split_part(resource,':',1) IN ('contact','progress','entry')
       OR resource IN ('collection:entries','collection:progress');

CREATE TABLE member_delivery_debits (
    company_id text NOT NULL,
    customer_id text NOT NULL,
    delivery_id text NOT NULL,
    entry_id text PRIMARY KEY,
    reversal_id text UNIQUE,
    FOREIGN KEY(company_id,customer_id,delivery_id) REFERENCES offline_deliveries(company_id,customer_id,id),
    FOREIGN KEY(company_id,customer_id,entry_id) REFERENCES member_value_entries(company_id,customer_id,id),
    FOREIGN KEY(company_id,customer_id,reversal_id) REFERENCES member_value_entries(company_id,customer_id,id)
);
CREATE UNIQUE INDEX member_delivery_one_active_debit
    ON member_delivery_debits(company_id,delivery_id) WHERE reversal_id IS NULL;
