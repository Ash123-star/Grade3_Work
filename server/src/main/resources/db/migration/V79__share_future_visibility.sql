-- 分享窗口的后续可见性：老窗口保留原“后续也可见”语义，新窗口默认只快照分享当时已有记录。
ALTER TABLE customer_share_windows ADD COLUMN include_future boolean NOT NULL DEFAULT true;
UPDATE customer_share_windows SET include_future = true;
ALTER TABLE customer_share_windows ALTER COLUMN include_future SET DEFAULT false;
ALTER TABLE customer_member_periods ADD COLUMN IF NOT EXISTS created_at timestamptz NOT NULL DEFAULT now();

-- 仅当 include_future=false 时，把条目/跟进/任务/会员历史展开为分享当时已有记录；
-- 字段始终展示最新值，会员摘要保持读取当前金额。
CREATE OR REPLACE VIEW current_customer_share_items AS
WITH active AS (
    SELECT * FROM customer_share_windows
    WHERE revoked_at IS NULL AND starts_at <= statement_timestamp()
      AND (ends_at IS NULL OR statement_timestamp() < ends_at)
),
direct AS (
    SELECT a.company_id, a.customer_id, a.recipient_id, a.id, a.delegable, a.source_request, a.ends_at, i.resource
    FROM active a JOIN customer_share_items i ON i.window_id = a.id
    WHERE i.parent_window IS NULL
      AND (a.include_future OR i.resource NOT IN
            ('collection:entries','collection:progress','collection:tasks','collection:memberHistory'))
)
SELECT * FROM direct
UNION ALL
SELECT a.company_id, a.customer_id, a.recipient_id, a.id, a.delegable, a.source_request, a.ends_at,
       'entry:' || e.id
FROM active a JOIN customer_share_items i ON i.window_id = a.id AND i.resource = 'collection:entries'
JOIN customer_entries e ON e.company_id = a.company_id AND e.customer_id = a.customer_id
WHERE NOT a.include_future AND i.parent_window IS NULL AND e.created_at < a.created_at
UNION ALL
SELECT a.company_id, a.customer_id, a.recipient_id, a.id, a.delegable, a.source_request, a.ends_at,
       'progress:' || p.id
FROM active a JOIN customer_share_items i ON i.window_id = a.id AND i.resource = 'collection:progress'
JOIN customer_progress p ON p.company_id = a.company_id AND p.customer_id = a.customer_id
WHERE NOT a.include_future AND i.parent_window IS NULL
  AND coalesce(p.submitted_at, p.created_at) < a.created_at
UNION ALL
SELECT a.company_id, a.customer_id, a.recipient_id, a.id, a.delegable, a.source_request, a.ends_at,
       'task:' || t.id
FROM active a JOIN customer_share_items i ON i.window_id = a.id AND i.resource = 'collection:tasks'
JOIN task_label_links x ON x.company_id = a.company_id
JOIN tasks t ON t.company_id = x.company_id AND t.id = x.task_id
JOIN task_labels l ON l.company_id = x.company_id AND l.id = x.label_id
WHERE NOT a.include_future AND i.parent_window IS NULL
  AND l.customer_id = a.customer_id AND l.department_id IS NULL AND l.status = 'ACTIVE'
  AND t.created_at < a.created_at AND x.created_at < a.created_at
UNION ALL
SELECT a.company_id, a.customer_id, a.recipient_id, a.id, a.delegable, a.source_request, a.ends_at,
       'memberHistoryBefore:' || to_char(a.created_at AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS.MS"Z"')
FROM active a JOIN customer_share_items i ON i.window_id = a.id AND i.resource = 'collection:memberHistory'
WHERE NOT a.include_future AND i.parent_window IS NULL;

-- 任一有效分享窗口内的员工都是对接员工，不再要求额外的跟进权限资源。
CREATE OR REPLACE VIEW active_customer_share_holders AS
SELECT DISTINCT w.company_id, w.customer_id, w.recipient_id AS user_id
FROM customer_share_windows w
JOIN customer_share_items i ON i.window_id = w.id AND i.parent_window IS NULL
JOIN users u ON u.company_id = w.company_id AND u.id = w.recipient_id
JOIN customers c ON c.company_id = w.company_id AND c.id = w.customer_id
WHERE w.revoked_at IS NULL AND w.starts_at <= statement_timestamp()
  AND (w.ends_at IS NULL OR statement_timestamp() < w.ends_at)
  AND u.status = 'ACTIVE' AND NOT u.must_change_password AND c.status = 'ACTIVE';

CREATE OR REPLACE VIEW active_customer_owners AS
SELECT company_id, customer_id, user_id FROM active_customer_share_holders;

-- 对接员工至少能看到名称/类型/状态等身份字段；明细仍只来自有效分享项。
CREATE OR REPLACE VIEW customer_read_grants AS
SELECT company_id, customer_id, recipient_id, resource FROM effective_customer_grants
UNION
SELECT o.company_id, o.customer_id, o.user_id, r.resource
FROM active_customer_owners o
CROSS JOIN (VALUES ('field:name'),('field:kind'),('field:status'),('field:ownerId'),
    ('field:ownerName'),('field:lastFollowUpAt')) r(resource);

-- 所有被分享员工统一按可见范围提交修改申请，不再另设“允许修改资料”权限。
CREATE OR REPLACE VIEW editable_customer_grants AS
SELECT company_id, customer_id, recipient_id, resource FROM customer_read_grants;
