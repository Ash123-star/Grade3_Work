ALTER TABLE customer_progress ADD COLUMN follow_up_type varchar(32) NOT NULL DEFAULT 'OTHER'
    CHECK (follow_up_type IN ('PHONE','WECHAT','VISIT','BANQUET','EVENT','CALLBACK','OTHER')),
    ADD COLUMN next_follow_up_at timestamptz;

ALTER TABLE review_requests DROP CONSTRAINT review_requests_kind_valid;
ALTER TABLE review_requests ADD CONSTRAINT review_requests_kind_valid CHECK (kind IN (
    'MEMBERSHIP','REVIEWER','POLICY','USER','DEPARTMENT','TEAM','COMPANY_ITEM','LOG','TASK',
    'TASK_REASSIGN','TASK_RESCHEDULE','MEMORY','PROCEDURE','TASK_CREATE','TASK_DELETE','OFFLINE_DELIVERY',
    'CUSTOMER_UPDATE','CUSTOMER_ENTRY_UPDATE'
));
CREATE UNIQUE INDEX customer_change_pending_idx ON review_requests(company_id,target_id,applicant_id)
    WHERE kind IN ('CUSTOMER_UPDATE','CUSTOMER_ENTRY_UPDATE') AND status='PENDING';
CREATE TABLE customer_change_commands (
    company_id text NOT NULL, actor_id text NOT NULL, key varchar(128) NOT NULL,
    request_hash char(64) NOT NULL, receipt jsonb NOT NULL,
    PRIMARY KEY(company_id,actor_id,key), FOREIGN KEY(company_id,actor_id) REFERENCES users(company_id,id)
);
