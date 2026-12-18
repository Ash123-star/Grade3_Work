-- Issue #130 D06: an explicit company fallback reviewer for non-CRM requests
-- that have no current direct manager, plus per-request explicit assignment.
CREATE TABLE company_review_fallbacks (
    company_id text PRIMARY KEY REFERENCES companies,
    reviewer_id text NOT NULL,
    version integer NOT NULL DEFAULT 1 CHECK (version > 0),
    updated_by text NOT NULL,
    updated_at timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (company_id, reviewer_id) REFERENCES users(company_id, id),
    FOREIGN KEY (company_id, updated_by) REFERENCES users(company_id, id)
);

ALTER TABLE review_requests ADD COLUMN fallback_reviewer_id text;
ALTER TABLE review_requests ADD CONSTRAINT review_requests_fallback_fk
    FOREIGN KEY (company_id, fallback_reviewer_id) REFERENCES users(company_id, id);

CREATE INDEX review_requests_pending_fallback ON review_requests(company_id, fallback_reviewer_id)
    WHERE status = 'PENDING' AND fallback_reviewer_id IS NOT NULL;
