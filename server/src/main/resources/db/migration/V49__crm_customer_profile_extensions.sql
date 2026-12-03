ALTER TABLE customers
    ADD gender varchar(16) CHECK (gender IN ('男','女')),
    ADD birth_date date,
    ADD wechat varchar(64), ADD address varchar(255),
    ADD credit_code varchar(32), ADD industry varchar(64),
    ADD company_scale varchar(16) CHECK (company_scale IN ('MICRO','SMALL','MEDIUM','LARGE')),
    ADD website varchar(255), ADD company_profile varchar(1000),
    ADD source varchar(32) CHECK (source IN ('MALL','PERFORMANCE','PRIVATE_BANQUET','COMPANY_VISIT','SALON','PARTNER_REFERRAL','OTHER')),
    ADD tier varchar(32) NOT NULL DEFAULT 'STANDARD' CHECK (tier IN ('STANDARD','SILVER','GOLD','BLACK_VIP','STRATEGIC')),
    ADD lifecycle_stage varchar(32) NOT NULL DEFAULT 'LEAD' CHECK (lifecycle_stage IN ('LEAD','PROSPECT','ACTIVE_CUSTOMER','AT_RISK','ARCHIVED')),
    ADD tags jsonb NOT NULL DEFAULT '[]' CHECK (jsonb_typeof(tags)='array' AND jsonb_array_length(tags)<=20),
    ADD last_follow_up_at timestamptz;
UPDATE customers c SET last_follow_up_at=p.last_at FROM
    (SELECT company_id,customer_id,max(created_at) last_at FROM customer_progress GROUP BY company_id,customer_id) p
    WHERE c.company_id=p.company_id AND c.id=p.customer_id;
CREATE UNIQUE INDEX customers_active_credit_idx ON customers(company_id,credit_code) WHERE status='ACTIVE' AND credit_code<>'';
CREATE INDEX customers_tier_idx ON customers(company_id,tier);
CREATE INDEX customers_lifecycle_idx ON customers(company_id,lifecycle_stage);
CREATE INDEX customers_source_idx ON customers(company_id,source);
CREATE INDEX customers_follow_up_idx ON customers(company_id,last_follow_up_at DESC NULLS LAST,id);
ALTER TABLE customer_entry_grants DROP CONSTRAINT customer_entry_grants_resource_check;
ALTER TABLE customer_entry_grants ADD CHECK (resource ~ '^(field|entry|progress|contact):[^:]+$');
