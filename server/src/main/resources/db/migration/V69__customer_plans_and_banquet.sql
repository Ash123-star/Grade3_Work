ALTER TABLE customer_share_windows ADD COLUMN revoked_at timestamptz;
CREATE OR REPLACE VIEW current_customer_share_items AS
SELECT w.company_id,w.customer_id,w.recipient_id,w.id,w.delegable,w.source_request,w.ends_at,i.resource
FROM customer_share_windows w JOIN customer_share_items i ON i.window_id=w.id
WHERE w.revoked_at IS NULL AND w.starts_at<=statement_timestamp()
 AND (w.ends_at IS NULL OR statement_timestamp()<w.ends_at) AND i.parent_window IS NULL;

CREATE TABLE customer_member_periods (
    id text PRIMARY KEY,company_id text NOT NULL, customer_id text NOT NULL,member_no text NOT NULL,
    starts_on date NOT NULL,ends_on date NOT NULL,source_ref text NOT NULL,
    paid numeric(20,2) CHECK(paid>=0), redeemed numeric(20,2) CHECK(redeemed>=0),
    remaining numeric(20,2) CHECK(remaining>=0),
    used_progress text UNIQUE,used_at timestamptz,
    FOREIGN KEY(company_id,customer_id) REFERENCES customers(company_id,id),
    FOREIGN KEY(company_id,used_progress) REFERENCES customer_progress(company_id,id),
    UNIQUE(company_id,customer_id,starts_on), UNIQUE(company_id,source_ref),
    CHECK (starts_on<=ends_on AND btrim(member_no)<>'' AND btrim(source_ref)<>''),
    CHECK ((used_progress IS NULL)=(used_at IS NULL))
);
CREATE FUNCTION guard_member_period() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    PERFORM id FROM customers WHERE company_id=NEW.company_id AND id=NEW.customer_id FOR UPDATE;
    IF EXISTS (SELECT 1 FROM customer_member_periods WHERE company_id=NEW.company_id AND id<>NEW.id
       AND ((customer_id=NEW.customer_id AND starts_on<=NEW.ends_on AND ends_on>=NEW.starts_on)
         OR (member_no=NEW.member_no AND customer_id<>NEW.customer_id))) THEN
        RAISE EXCEPTION 'membership period or identity conflicts' USING ERRCODE='23505';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER guard_member_period BEFORE INSERT OR UPDATE OF starts_on,ends_on,customer_id,member_no
 ON customer_member_periods FOR EACH ROW EXECUTE FUNCTION guard_member_period();
ALTER TABLE customer_progress ADD COLUMN details jsonb NOT NULL DEFAULT '{}', ADD COLUMN submitted_at timestamptz;
CREATE INDEX customer_personal_plan_order ON customer_progress(company_id,customer_id,actor_id,submitted_at DESC,id DESC);
CREATE VIEW customer_personal_plans AS
WITH last_record AS (
 SELECT DISTINCT ON (company_id,customer_id,actor_id) company_id,customer_id,actor_id,id,next_follow_up_at
 FROM customer_progress WHERE submitted_at IS NOT NULL
 ORDER BY company_id,customer_id,actor_id,submitted_at DESC,id DESC
)
SELECT p.* FROM last_record p JOIN customers c ON (c.company_id,c.id)=(p.company_id,p.customer_id)
 JOIN users u ON (u.company_id,u.id)=(p.company_id,p.actor_id)
 WHERE p.next_follow_up_at IS NOT NULL AND c.status='ACTIVE' AND u.status='ACTIVE' AND NOT u.must_change_password
 AND (u.role='FOUNDER' OR EXISTS (SELECT 1 FROM active_customer_owners o WHERE
    (o.company_id,o.customer_id,o.user_id)=(p.company_id,p.customer_id,p.actor_id)));
