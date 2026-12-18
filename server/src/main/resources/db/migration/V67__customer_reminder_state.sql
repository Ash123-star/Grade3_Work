CREATE TABLE customer_reminder_state (
    company_id text NOT NULL,
    customer_id text NOT NULL,
    category text NOT NULL CHECK (category IN ('FOLLOW','QUIET','BIRTHDAY')),
    occurrence text NOT NULL,
    handled boolean NOT NULL,
    version integer NOT NULL CHECK (version > 0),
    actor_id text NOT NULL,
    updated_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (company_id, customer_id, category),
    FOREIGN KEY (company_id, customer_id) REFERENCES customers(company_id,id) ON DELETE CASCADE,
    FOREIGN KEY (company_id, actor_id) REFERENCES users(company_id,id)
);
