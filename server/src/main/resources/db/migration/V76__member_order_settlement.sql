-- A membership allowance is not cash paid. Keep historical values and all banquet references.
ALTER TABLE customer_member_periods ADD COLUMN allowance numeric(20,2),
    ADD UNIQUE(company_id,id),
    ADD CONSTRAINT member_allowance_balanced CHECK (allowance IS NULL OR
        (allowance=10000 AND remaining IS NOT NULL AND redeemed IS NOT NULL AND remaining+redeemed=allowance));
CREATE TABLE member_import_batches (
    company_id text NOT NULL, id text NOT NULL, actor_id text NOT NULL, file_hash text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(), source_rows integer NOT NULL, receipt jsonb NOT NULL,
    PRIMARY KEY(company_id,id), FOREIGN KEY(company_id,actor_id) REFERENCES users(company_id,id)
);
CREATE TABLE member_import_orders (
    company_id text NOT NULL, order_no text NOT NULL, batch_id text NOT NULL, period_id text NOT NULL,
    source_rows jsonb NOT NULL, amount numeric(20,2) NOT NULL CHECK(amount>=0), won boolean NOT NULL,
    balance_before numeric(20,2) NOT NULL, deducted numeric(20,2) NOT NULL, balance_after numeric(20,2) NOT NULL,
    PRIMARY KEY(company_id,order_no),
    FOREIGN KEY(company_id,batch_id) REFERENCES member_import_batches(company_id,id),
    FOREIGN KEY(company_id,period_id) REFERENCES customer_member_periods(company_id,id),
    CHECK(balance_before>=0 AND deducted=CASE WHEN won THEN least(amount,balance_before) ELSE 0 END
        AND balance_after=balance_before-deducted)
);
CREATE INDEX member_import_orders_batch ON member_import_orders(company_id,batch_id);
CREATE INDEX member_import_orders_period ON member_import_orders(company_id,period_id);
