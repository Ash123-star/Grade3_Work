-- Independent CNY ledger. Never interpret legacy use counts as money.
CREATE TABLE member_value_accounts (
    company_id text NOT NULL, customer_id text NOT NULL, expires_on date,
    PRIMARY KEY (company_id,customer_id),
    FOREIGN KEY (company_id,customer_id) REFERENCES customers(company_id,id)
);
CREATE TABLE member_value_sources (
    id text PRIMARY KEY, company_id text NOT NULL, customer_id text NOT NULL,
    sha256 text NOT NULL, actor_id text NOT NULL, created_at timestamptz NOT NULL DEFAULT now(),
    cutoff_note text NOT NULL, source_rows jsonb NOT NULL, decisions jsonb NOT NULL,
    UNIQUE(company_id,customer_id,id), UNIQUE(company_id,customer_id,sha256),
    FOREIGN KEY (company_id,customer_id) REFERENCES member_value_accounts,
    FOREIGN KEY (company_id,actor_id) REFERENCES users(company_id,id)
);
CREATE TABLE member_value_entries (
    id text PRIMARY KEY, company_id text NOT NULL, customer_id text NOT NULL,
    kind text NOT NULL, amount numeric(20,2) NOT NULL CHECK (amount>=0),
    balance_before numeric(20,2) NOT NULL CHECK (balance_before>=0),
    balance_after numeric(20,2) NOT NULL CHECK (balance_after>=0),
    actor_id text NOT NULL, actor_name text NOT NULL, created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    business_at timestamptz NOT NULL, detail jsonb NOT NULL, request_key text NOT NULL,
    source_id text, order_no text, order_hash text, reversal_of text UNIQUE,
    UNIQUE(company_id,customer_id,id), UNIQUE(company_id,order_no),
    FOREIGN KEY (company_id,customer_id) REFERENCES member_value_accounts,
    FOREIGN KEY (company_id,actor_id) REFERENCES users(company_id,id),
    FOREIGN KEY (company_id,customer_id,source_id) REFERENCES member_value_sources(company_id,customer_id,id),
    FOREIGN KEY (company_id,customer_id,reversal_of) REFERENCES member_value_entries(company_id,customer_id,id),
    CHECK (kind IN ('CREDIT','OPENING_USED','DEBIT','REVERSAL')),
    CHECK ((kind='CREDIT')=(order_no IS NOT NULL) AND (kind='CREDIT')=(order_hash IS NOT NULL)),
    CHECK ((kind IN ('CREDIT','OPENING_USED'))=(source_id IS NOT NULL)),
    CHECK ((kind='REVERSAL')=(reversal_of IS NOT NULL)),
    CHECK (kind IN ('CREDIT','OPENING_USED') OR amount>0),
    CHECK (balance_after = balance_before + CASE WHEN kind IN ('CREDIT','REVERSAL') THEN amount ELSE -amount END)
);
CREATE UNIQUE INDEX member_value_opening_once ON member_value_entries(company_id,customer_id) WHERE kind='OPENING_USED';
CREATE INDEX member_value_history ON member_value_entries(company_id,customer_id,created_at,id);
CREATE TABLE member_value_allocations (
    company_id text NOT NULL, customer_id text NOT NULL, entry_id text NOT NULL, credit_id text NOT NULL,
    amount numeric(20,2) NOT NULL CHECK (amount<>0), PRIMARY KEY(entry_id,credit_id),
    FOREIGN KEY (company_id,customer_id,entry_id) REFERENCES member_value_entries(company_id,customer_id,id),
    FOREIGN KEY (company_id,customer_id,credit_id) REFERENCES member_value_entries(company_id,customer_id,id)
);
CREATE INDEX member_value_allocated_credit ON member_value_allocations(credit_id);
