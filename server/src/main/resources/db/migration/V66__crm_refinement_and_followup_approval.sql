DO $$
DECLARE c_name text;
BEGIN
    FOR c_name IN
        SELECT con.conname FROM pg_constraint con
        JOIN pg_attribute att ON att.attrelid=con.conrelid AND con.conkey=ARRAY[att.attnum]
        WHERE con.conrelid='customers'::regclass AND att.attname='tier' AND con.contype='c'
    LOOP
        EXECUTE format('ALTER TABLE customers DROP CONSTRAINT %I',c_name);
    END LOOP;
END $$;
UPDATE customers SET tier=CASE WHEN tier='STANDARD' THEN 'NORMAL' ELSE 'VIP' END;
ALTER TABLE customers ALTER COLUMN tier SET DEFAULT 'NORMAL',
    ADD CONSTRAINT customers_tier_valid CHECK (tier IN ('NORMAL','VIP'));
ALTER TABLE users ADD COLUMN job_title varchar(64);

CREATE TABLE customer_owners (
    company_id text NOT NULL, customer_id text NOT NULL, user_id text NOT NULL,
    position int NOT NULL CHECK (position BETWEEN 0 AND 19),
    assigned_by text, created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY(company_id,customer_id,user_id),
    UNIQUE(company_id,customer_id,position),
    FOREIGN KEY(company_id,customer_id) REFERENCES customers(company_id,id) ON DELETE CASCADE,
    FOREIGN KEY(company_id,user_id) REFERENCES users(company_id,id),
    FOREIGN KEY(company_id,assigned_by) REFERENCES users(company_id,id)
);
CREATE INDEX customer_owners_user_idx ON customer_owners(company_id,user_id,customer_id);
INSERT INTO customer_owners(company_id,customer_id,user_id,position,created_at)
SELECT company_id,id,owner_id,0,created_at FROM customers WHERE owner_id IS NOT NULL;

UPDATE customer_share_windows SET delegable=false WHERE delegable;
ALTER TABLE customer_share_windows ADD CONSTRAINT customer_share_windows_no_delegate CHECK (NOT delegable);

-- Explicit grants also drive participation and profile revisions. Assignment must not expand those.
CREATE VIEW active_customer_owners AS
SELECT o.company_id,o.customer_id,o.user_id FROM customer_owners o
JOIN users u ON u.company_id=o.company_id AND u.id=o.user_id
WHERE u.status='ACTIVE' AND NOT u.must_change_password;
CREATE VIEW customer_read_grants AS
SELECT company_id,customer_id,recipient_id,resource FROM effective_customer_grants
UNION
SELECT company_id,customer_id,user_id,r.resource FROM active_customer_owners
CROSS JOIN (VALUES ('field:name'),('field:kind'),('field:status'),('field:ownerId'),
    ('field:ownerName'),('field:lastFollowUpAt'),('collection:progress')) r(resource);

ALTER TABLE review_requests DROP CONSTRAINT review_requests_kind_valid;
ALTER TABLE review_requests ADD CONSTRAINT review_requests_kind_valid CHECK (kind IN (
    'MEMBERSHIP','REVIEWER','POLICY','USER','DEPARTMENT','TEAM','COMPANY_ITEM','LOG','TASK','TASK_REASSIGN',
    'TASK_RESCHEDULE','MEMORY','PROCEDURE','TASK_CREATE','TASK_DELETE','OFFLINE_DELIVERY',
    'CUSTOMER_UPDATE','CUSTOMER_ENTRY_UPDATE','CUSTOMER_ACCESS','CUSTOMER_FOLLOWUP'));
CREATE INDEX customer_followup_reviews_idx ON review_requests(company_id,target_id,created_at DESC)
    WHERE kind='CUSTOMER_FOLLOWUP' AND status IN ('PENDING','REJECTED');
ALTER TABLE customer_progress
    ADD COLUMN review_request_id text UNIQUE,
    ADD COLUMN approved_by text,
    ADD COLUMN approved_at timestamptz,
    ADD FOREIGN KEY(company_id,review_request_id) REFERENCES review_requests(company_id,id),
    ADD FOREIGN KEY(company_id,approved_by) REFERENCES users(company_id,id);
CREATE TABLE customer_progress_pending_attachments (
    company_id text NOT NULL, review_request_id text NOT NULL, attachment_id text NOT NULL UNIQUE,
    created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY(company_id,review_request_id,attachment_id),
    FOREIGN KEY(company_id,review_request_id) REFERENCES review_requests(company_id,id) ON DELETE CASCADE,
    FOREIGN KEY(company_id,attachment_id) REFERENCES attachments(company_id,id)
);
CREATE VIEW customer_bound_files AS
SELECT attachment_id FROM customer_progress_attachments
UNION ALL SELECT attachment_id FROM customer_progress_pending_attachments
UNION ALL SELECT attachment_id FROM customer_participation_attachments;
