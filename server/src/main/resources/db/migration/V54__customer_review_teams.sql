CREATE TABLE customer_share_windows (
    id text PRIMARY KEY, company_id text NOT NULL, customer_id text NOT NULL,
    recipient_id text NOT NULL, granted_by text NOT NULL, reason text NOT NULL,
    starts_at timestamptz NOT NULL, ends_at timestamptz, delegable boolean NOT NULL DEFAULT false,
    source_request text UNIQUE REFERENCES review_requests(id),
    created_at timestamptz NOT NULL DEFAULT now(),
    CHECK (source_request IS NULL OR NOT delegable),
    CHECK (ends_at IS NULL OR ends_at > starts_at),
    FOREIGN KEY (company_id,customer_id) REFERENCES customers(company_id,id) ON DELETE CASCADE,
    FOREIGN KEY (company_id,recipient_id) REFERENCES users(company_id,id),
    FOREIGN KEY (company_id,granted_by) REFERENCES users(company_id,id)
);
CREATE INDEX customer_share_recipient_idx ON customer_share_windows(company_id,recipient_id,customer_id,starts_at);
CREATE TABLE customer_share_items (
    window_id text NOT NULL REFERENCES customer_share_windows(id) ON DELETE CASCADE,
    resource text NOT NULL,
    parent_window text REFERENCES customer_share_windows(id) DEFERRABLE INITIALLY DEFERRED,
    PRIMARY KEY(window_id,resource)
);
CREATE VIEW current_customer_share_items AS
SELECT w.company_id,w.customer_id,w.recipient_id,w.id,w.delegable,w.source_request,w.ends_at,i.resource
FROM customer_share_windows w JOIN customer_share_items i ON i.window_id=w.id
LEFT JOIN customer_share_windows p ON p.id=i.parent_window AND p.company_id=w.company_id AND p.customer_id=w.customer_id
    AND p.recipient_id=w.granted_by AND p.source_request IS NULL AND p.delegable
WHERE w.starts_at<=statement_timestamp() AND (w.ends_at IS NULL OR statement_timestamp()<w.ends_at)
    AND (i.parent_window IS NULL OR (p.starts_at<=statement_timestamp() AND (p.ends_at IS NULL OR statement_timestamp()<p.ends_at)
        AND EXISTS (SELECT 1 FROM users u WHERE u.company_id=p.company_id AND u.id=p.recipient_id AND u.status='ACTIVE' AND NOT u.must_change_password)));

CREATE VIEW effective_customer_grants AS
SELECT company_id,customer_id,recipient_id,resource FROM customer_entry_grants
UNION SELECT company_id,customer_id,recipient_id,resource FROM current_customer_share_items;
CREATE VIEW editable_customer_grants AS
SELECT company_id,customer_id,recipient_id,resource FROM customer_entry_grants
UNION SELECT company_id,customer_id,recipient_id,resource FROM current_customer_share_items WHERE source_request IS NULL;

-- Routing and approval use the same proof for each requested item.
CREATE FUNCTION customer_delegation_source(tenant text,customer text,holder text,item text,requested_end timestamptz)
RETURNS text LANGUAGE sql STABLE AS $$
    SELECT g.id FROM current_customer_share_items g WHERE g.company_id=tenant AND g.customer_id=customer
      AND g.recipient_id=holder AND g.delegable AND g.source_request IS NULL
      AND (g.resource=item OR (item LIKE 'contact:%' AND g.resource='field:contacts')
          OR (item LIKE 'entry:%' AND g.resource='collection:entries') OR (item LIKE 'progress:%' AND g.resource='collection:progress'))
      AND (g.ends_at IS NULL OR g.ends_at>=requested_end) ORDER BY g.ends_at NULLS LAST,g.id LIMIT 1
$$;
ALTER TABLE review_requests DROP CONSTRAINT review_requests_kind_valid;
ALTER TABLE review_requests ADD CONSTRAINT review_requests_kind_valid CHECK (kind IN (
    'MEMBERSHIP','REVIEWER','POLICY','USER','DEPARTMENT','TEAM','COMPANY_ITEM','LOG','TASK','TASK_REASSIGN',
    'TASK_RESCHEDULE','MEMORY','PROCEDURE','TASK_CREATE','TASK_DELETE','OFFLINE_DELIVERY',
    'CUSTOMER_UPDATE','CUSTOMER_ENTRY_UPDATE','CUSTOMER_ACCESS'));
CREATE UNIQUE INDEX customer_access_pending_idx ON review_requests(company_id,target_id,applicant_id)
    WHERE kind='CUSTOMER_ACCESS' AND status='PENDING';

CREATE TABLE customer_review_teams (
    company_id text NOT NULL, customer_id text NOT NULL,
    lead_id text NOT NULL, founder_id text NOT NULL,
    version integer NOT NULL CHECK (version > 0),
    PRIMARY KEY (company_id, customer_id),
    FOREIGN KEY (company_id, customer_id) REFERENCES customers(company_id,id) ON DELETE CASCADE,
    FOREIGN KEY (company_id, lead_id) REFERENCES users(company_id,id),
    FOREIGN KEY (company_id, founder_id) REFERENCES users(company_id,id)
);
CREATE INDEX customers_discovery_idx ON customers(company_id, name, id) WHERE status='ACTIVE';

ALTER TABLE review_requests DROP CONSTRAINT review_requests_approval_mode_valid,
    DROP CONSTRAINT review_requests_decision_source_valid;
ALTER TABLE review_requests ADD CONSTRAINT review_requests_approval_mode_valid CHECK (
    approval_mode IN ('DIRECT_MANAGER','ADMIN_MEMBERSHIP','FOUNDER_PEER','LEGACY')
    OR (kind='TASK_CREATE' AND approval_mode IN ('TASK_MANAGER','TASK_RECIPIENT'))
    OR (kind IN ('CUSTOMER_ACCESS','CUSTOMER_UPDATE','CUSTOMER_ENTRY_UPDATE') AND approval_mode='CUSTOMER_TEAM')),
    ADD CONSTRAINT review_requests_decision_source_valid CHECK (
    decision_source IS NULL OR decision_source IN ('DIRECT_MANAGER','ADMIN_MEMBERSHIP','FOUNDER_PEER','FOUNDER_EXEMPT')
    OR (kind='TASK_CREATE' AND decision_source IN ('TASK_MANAGER','TASK_RECIPIENT'))
    OR (kind IN ('CUSTOMER_ACCESS','CUSTOMER_UPDATE','CUSTOMER_ENTRY_UPDATE') AND decision_source='CUSTOMER_TEAM'));

-- A legacy candidate without a server-authored scope may only go to its explicitly bound founder.
CREATE VIEW customer_review_routes AS
SELECT r.id AS request_id, coalesce(lead.id, founder.id) AS reviewer_id, t.version AS team_version
FROM review_requests r
LEFT JOIN customer_review_teams t ON t.company_id=r.company_id AND t.customer_id=r.target_id
LEFT JOIN users lead ON lead.company_id=t.company_id AND lead.id=t.lead_id AND lead.id<>r.applicant_id
    AND lead.status='ACTIVE' AND NOT lead.must_change_password
    AND (lead.role='FOUNDER' OR (jsonb_array_length(r.candidate->'reviewResources')>0 AND NOT EXISTS (
        SELECT 1 FROM jsonb_array_elements_text(r.candidate->'reviewResources') scope(resource)
        WHERE CASE WHEN r.kind='CUSTOMER_ACCESS' THEN customer_delegation_source(t.company_id,t.customer_id,t.lead_id,
            scope.resource,(r.candidate->>'endsAt')::timestamptz) IS NULL ELSE NOT EXISTS (SELECT 1 FROM editable_customer_grants g WHERE g.company_id=t.company_id
            AND g.customer_id=t.customer_id AND g.recipient_id=t.lead_id
            AND (g.resource=scope.resource OR (scope.resource LIKE 'contact:%' AND g.resource='field:contacts')
                OR (scope.resource LIKE 'entry:%' AND g.resource='collection:entries'))) END)))
LEFT JOIN users founder ON founder.company_id=t.company_id AND founder.id=t.founder_id
    AND founder.role='FOUNDER' AND founder.status='ACTIVE' AND NOT founder.must_change_password AND founder.id<>r.applicant_id
WHERE r.kind IN ('CUSTOMER_ACCESS','CUSTOMER_UPDATE','CUSTOMER_ENTRY_UPDATE');

UPDATE review_steps s SET state='SUPERSEDED', decided_at=now(), reason='等待配置客户服务团队'
FROM review_requests r WHERE r.id=s.request_id AND r.kind IN ('CUSTOMER_UPDATE','CUSTOMER_ENTRY_UPDATE')
    AND r.status='PENDING' AND s.state='PENDING';
UPDATE review_requests SET approval_mode='CUSTOMER_TEAM'
WHERE kind IN ('CUSTOMER_UPDATE','CUSTOMER_ENTRY_UPDATE') AND status='PENDING';
