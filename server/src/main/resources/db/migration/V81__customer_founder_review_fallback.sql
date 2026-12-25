CREATE OR REPLACE VIEW customer_review_routes AS
SELECT r.id AS request_id, selected.id AS reviewer_id, c.version AS team_version
FROM review_requests r
LEFT JOIN customers c ON (c.company_id,c.id)=(r.company_id,r.target_id)
LEFT JOIN company_review_fallbacks fallback ON fallback.company_id=r.company_id
LEFT JOIN LATERAL (
    SELECT s.reviewer_id
    FROM review_steps s
    WHERE s.request_id=r.id AND (
        (r.status='PENDING' AND s.state='PENDING')
        OR (r.status<>'PENDING' AND s.state IN ('APPROVED','REJECTED')))
    ORDER BY s.position DESC
    LIMIT 1
) assigned ON true
LEFT JOIN LATERAL (
    SELECT u.id
    FROM users u
    WHERE c.id IS NOT NULL AND u.company_id=r.company_id AND u.role='FOUNDER' AND u.status='ACTIVE'
      AND NOT u.must_change_password AND u.id<>r.applicant_id
      AND (r.status='PENDING' OR u.id=assigned.reviewer_id)
    ORDER BY CASE
        WHEN u.id=c.review_founder_id AND c.review_founder_id IS DISTINCT FROM c.created_by THEN 0
        WHEN u.id=assigned.reviewer_id THEN 1
        WHEN u.id=COALESCE(c.review_founder_id,c.created_by) THEN 2
        WHEN u.id=fallback.reviewer_id THEN 3
        ELSE 4
    END, u.id COLLATE "C"
    LIMIT 1
) selected ON true
WHERE r.kind IN ('CUSTOMER_UPDATE','CUSTOMER_ENTRY_UPDATE','CUSTOMER_ACCESS','CUSTOMER_FOLLOWUP');

-- The existing recovery job reassigns old pending requests under its normal row locks.
UPDATE review_requests
SET routing_checked_at=NULL
WHERE status='PENDING'
  AND kind IN ('CUSTOMER_UPDATE','CUSTOMER_ENTRY_UPDATE','CUSTOMER_ACCESS','CUSTOMER_FOLLOWUP');
