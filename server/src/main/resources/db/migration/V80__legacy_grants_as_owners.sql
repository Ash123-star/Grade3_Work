-- 旧条目授权同样代表分享关系：有效接收人并入对接员工，避免历史授权与新分享窗口行为分叉。
CREATE OR REPLACE VIEW active_customer_share_holders AS
SELECT DISTINCT w.company_id, w.customer_id, w.recipient_id AS user_id
FROM customer_share_windows w
JOIN customer_share_items i ON i.window_id = w.id AND i.parent_window IS NULL
JOIN users u ON u.company_id = w.company_id AND u.id = w.recipient_id
JOIN customers c ON c.company_id = w.company_id AND c.id = w.customer_id
WHERE w.revoked_at IS NULL AND w.starts_at <= statement_timestamp()
  AND (w.ends_at IS NULL OR statement_timestamp() < w.ends_at)
  AND u.status = 'ACTIVE' AND NOT u.must_change_password AND c.status = 'ACTIVE'
UNION
SELECT DISTINCT g.company_id, g.customer_id, g.recipient_id AS user_id
FROM customer_entry_grants g
JOIN users u ON u.company_id = g.company_id AND u.id = g.recipient_id
JOIN customers c ON c.company_id = g.company_id AND c.id = g.customer_id
WHERE u.status = 'ACTIVE' AND NOT u.must_change_password AND c.status = 'ACTIVE';

CREATE OR REPLACE VIEW active_customer_owners AS
SELECT company_id, customer_id, user_id FROM active_customer_share_holders;

-- 分享快照截止时间保留微秒，避免分享瞬间前后的会员流水被毫秒截断误判。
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
       'memberHistoryBefore:' || to_char(a.created_at AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS.US"Z"')
FROM active a JOIN customer_share_items i ON i.window_id = a.id AND i.resource = 'collection:memberHistory'
WHERE NOT a.include_future AND i.parent_window IS NULL;
