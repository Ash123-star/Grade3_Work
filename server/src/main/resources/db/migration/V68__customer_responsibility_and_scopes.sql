ALTER TABLE sessions ADD COLUMN web_admin boolean NOT NULL DEFAULT false;
ALTER TABLE customers ADD COLUMN created_by text, ADD COLUMN review_founder_id text,
    ADD COLUMN source_other varchar(100), ADD COLUMN preferences varchar(2000), ADD COLUMN cooperation varchar(2000),
    ADD COLUMN occupation varchar(100), ADD COLUMN employer varchar(200), ADD COLUMN job_title varchar(100),
    ADD FOREIGN KEY(company_id,created_by) REFERENCES users(company_id,id),
    ADD FOREIGN KEY(company_id,review_founder_id) REFERENCES users(company_id,id);
ALTER TABLE customers DROP CONSTRAINT customers_source_check,
    ADD CHECK (source IN ('MALL','PERFORMANCE','PRIVATE_BANQUET','COMPANY_VISIT','SALON','PARTNER_REFERRAL','OTHER','OUTREACH'));
-- Only unambiguous creation evidence. An owner, importer or legacy team is not a creator.
UPDATE customers c SET created_by=e.creator,review_founder_id=e.creator
FROM (SELECT a.company_id,a.object_id,min(a.actor_id) creator FROM audit_records a
      JOIN users u ON u.company_id=a.company_id AND u.id=a.actor_id
      WHERE a.type='CUSTOMER_CREATED' GROUP BY a.company_id,a.object_id
      HAVING count(DISTINCT a.actor_id)=1 AND bool_and(u.role='FOUNDER')) e
WHERE (c.company_id,c.id)=(e.company_id,e.object_id);
CREATE OR REPLACE VIEW customer_review_routes AS
SELECT r.id AS request_id,u.id AS reviewer_id,c.version AS team_version FROM review_requests r
LEFT JOIN customers c ON (c.company_id,c.id)=(r.company_id,r.target_id)
LEFT JOIN users u ON (u.company_id,u.id)=(c.company_id,c.review_founder_id)
 AND u.status='ACTIVE' AND u.role='FOUNDER' AND NOT u.must_change_password AND u.id<>r.applicant_id
WHERE r.kind IN ('CUSTOMER_UPDATE','CUSTOMER_ENTRY_UPDATE','CUSTOMER_ACCESS','CUSTOMER_FOLLOWUP');
ALTER TABLE review_requests DROP CONSTRAINT review_requests_approval_mode_valid,
    DROP CONSTRAINT review_requests_decision_source_valid,
    ADD CONSTRAINT review_requests_approval_mode_valid CHECK (
      approval_mode IN ('DIRECT_MANAGER','ADMIN_MEMBERSHIP','FOUNDER_PEER','LEGACY') OR
      (kind='TASK_CREATE' AND approval_mode IN ('TASK_MANAGER','TASK_RECIPIENT')) OR
      (kind IN ('CUSTOMER_UPDATE','CUSTOMER_ENTRY_UPDATE','CUSTOMER_ACCESS','CUSTOMER_FOLLOWUP') AND approval_mode='CUSTOMER_TEAM')),
    ADD CONSTRAINT review_requests_decision_source_valid CHECK (
      decision_source IS NULL OR decision_source IN ('DIRECT_MANAGER','ADMIN_MEMBERSHIP','FOUNDER_PEER','FOUNDER_EXEMPT') OR
      (kind='TASK_CREATE' AND decision_source IN ('TASK_MANAGER','TASK_RECIPIENT')) OR
      (kind IN ('CUSTOMER_UPDATE','CUSTOMER_ENTRY_UPDATE','CUSTOMER_ACCESS','CUSTOMER_FOLLOWUP') AND decision_source='CUSTOMER_TEAM'));
UPDATE review_steps s SET state='SUPERSEDED',decided_at=now(),reason='切换审核规则'
FROM review_requests r WHERE r.id=s.request_id AND r.status='PENDING' AND s.state='PENDING'
 AND (r.kind IN ('MEMBERSHIP','OFFLINE_DELIVERY','CUSTOMER_ACCESS','CUSTOMER_UPDATE','CUSTOMER_ENTRY_UPDATE','CUSTOMER_FOLLOWUP'));
UPDATE review_requests SET status='SUPERSEDED' WHERE status='PENDING' AND kind IN ('MEMBERSHIP','OFFLINE_DELIVERY');
UPDATE review_requests SET approval_mode='CUSTOMER_TEAM',fallback_reviewer_id=NULL,routing_checked_at=NULL
 WHERE kind IN ('CUSTOMER_UPDATE','CUSTOMER_ENTRY_UPDATE','CUSTOMER_ACCESS','CUSTOMER_FOLLOWUP') AND status='PENDING';
UPDATE review_routing_incidents i SET cause='请核实客户创建人或接任创始人' FROM review_requests r
 WHERE i.request_id=r.id AND r.approval_mode='CUSTOMER_TEAM' AND i.resolved_at IS NULL;
-- The old assignment table is retained as evidence only. Never infer read/write rights from it.
CREATE OR REPLACE VIEW active_customer_owners AS
SELECT DISTINCT g.company_id,g.customer_id,g.recipient_id AS user_id FROM effective_customer_grants g
JOIN users u ON (u.company_id,u.id)=(g.company_id,g.recipient_id)
JOIN customers c ON (c.company_id,c.id)=(g.company_id,g.customer_id)
WHERE g.resource='collection:followup' AND u.status='ACTIVE' AND NOT u.must_change_password AND c.status='ACTIVE';
CREATE OR REPLACE VIEW customer_read_grants AS SELECT * FROM effective_customer_grants;
CREATE OR REPLACE VIEW editable_customer_grants AS SELECT * FROM effective_customer_grants;
CREATE INDEX customer_share_item_access_idx ON customer_share_items(resource,window_id);

-- Resolve only unique names; a stable binding survives later renames.
CREATE FUNCTION link_customer_label() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE label_name text := normalize(btrim(NEW.name));
BEGIN
    IF TG_TABLE_NAME='task_labels' THEN
        IF NEW.customer_id IS NULL AND NEW.status='ACTIVE' AND NEW.department_id IS NULL THEN
            SELECT min(id) INTO NEW.customer_id FROM customers WHERE company_id=NEW.company_id
                AND status='ACTIVE' AND normalize(btrim(name))=label_name HAVING count(*)=1;
        END IF;
    ELSIF NEW.status='ACTIVE' THEN
        UPDATE task_labels SET customer_id=NEW.id,version=version+1 WHERE company_id=NEW.company_id
          AND department_id IS NULL AND customer_id IS NULL AND status='ACTIVE' AND normalize(btrim(name))=label_name
          AND NOT EXISTS(SELECT 1 FROM customers WHERE company_id=NEW.company_id AND status='ACTIVE'
                         AND id<>NEW.id AND normalize(btrim(name))=label_name);
    END IF;
    RETURN NEW;
END $$;
CREATE INDEX customers_match_name_idx ON customers(company_id,normalize(btrim(name))) WHERE status='ACTIVE';
CREATE TRIGGER associate_new_label BEFORE INSERT OR UPDATE OF name,status ON task_labels
 FOR EACH ROW EXECUTE FUNCTION link_customer_label();
CREATE TRIGGER associate_new_customer AFTER INSERT OR UPDATE OF name ON customers
 FOR EACH ROW EXECUTE FUNCTION link_customer_label();
UPDATE task_labels l SET customer_id=c.customer_id,version=version+1 FROM (
    SELECT company_id,normalize(btrim(name)) label_name,min(id) customer_id FROM customers
    WHERE status='ACTIVE' GROUP BY 1,2 HAVING count(*)=1
) c WHERE l.company_id=c.company_id AND normalize(btrim(l.name))=c.label_name AND l.customer_id IS NULL
 AND l.department_id IS NULL AND l.status='ACTIVE';
