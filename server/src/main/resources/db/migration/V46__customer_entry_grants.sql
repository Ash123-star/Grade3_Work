CREATE TABLE customer_entries (
    id text PRIMARY KEY,
    company_id text NOT NULL,
    customer_id text NOT NULL,
    title varchar(100) NOT NULL CHECK (length(trim(title)) > 0),
    content varchar(4000) NOT NULL CHECK (length(trim(content)) > 0),
    version integer NOT NULL DEFAULT 1 CHECK (version > 0),
    actor_id text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (company_id,customer_id) REFERENCES customers(company_id,id) ON DELETE CASCADE,
    FOREIGN KEY (company_id,actor_id) REFERENCES users(company_id,id)
);
CREATE INDEX customer_entries_customer_idx ON customer_entries(company_id,customer_id,id);

-- resource: field:<API字段>、entry:<条目ID>、progress:<跟进ID>。目标归属在持有客户锁时校验。
CREATE TABLE customer_entry_grants (
    company_id text NOT NULL,
    customer_id text NOT NULL,
    recipient_id text NOT NULL,
    resource varchar(256) NOT NULL CHECK (resource ~ '^(field|entry|progress):[^:]+$'),
    granted_by text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY(company_id,customer_id,recipient_id,resource),
    FOREIGN KEY (company_id,customer_id) REFERENCES customers(company_id,id) ON DELETE CASCADE,
    FOREIGN KEY (company_id,recipient_id) REFERENCES users(company_id,id),
    FOREIGN KEY (company_id,granted_by) REFERENCES users(company_id,id)
);
CREATE INDEX customer_entry_grants_reader_idx ON customer_entry_grants(company_id,recipient_id,customer_id);
