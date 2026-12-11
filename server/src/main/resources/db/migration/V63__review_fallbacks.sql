CREATE TABLE review_fallbacks (
    company_id text NOT NULL, applicant_id text NOT NULL, reviewer_id text, version integer NOT NULL CHECK(version>0),
    PRIMARY KEY(company_id,applicant_id),
    FOREIGN KEY(company_id,applicant_id) REFERENCES users(company_id,id),
    FOREIGN KEY(company_id,reviewer_id) REFERENCES users(company_id,id),
    CHECK(applicant_id<>reviewer_id)
);
CREATE FUNCTION effective_review_manager(tenant text, applicant text) RETURNS text LANGUAGE sql STABLE AS $$
    SELECT candidate.id FROM (
        SELECT m.id,0 priority FROM reporting_relations r
        JOIN users m ON m.company_id=r.company_id AND m.id=r.manager_id
        WHERE r.company_id=tenant AND r.employee_id=applicant AND m.id<>applicant
          AND m.status='ACTIVE' AND NOT m.must_change_password
        UNION ALL
        SELECT m.id,1 priority FROM review_fallbacks f JOIN users m ON m.company_id=f.company_id AND m.id=f.reviewer_id
        WHERE f.company_id=tenant AND f.applicant_id=applicant AND m.id<>applicant
          AND (m.role IN ('FOUNDER','DIRECTOR','LEADER') OR m.business_position IN ('GENERAL_MANAGER','DEPUTY_GENERAL_MANAGER')) AND m.status='ACTIVE' AND NOT m.must_change_password
          AND NOT EXISTS (WITH RECURSIVE chain(id,path) AS (
              SELECT manager_id,ARRAY[employee_id,manager_id] FROM reporting_relations WHERE company_id=tenant AND employee_id=m.id
              UNION ALL SELECT r.manager_id,c.path||r.manager_id FROM reporting_relations r JOIN chain c ON r.employee_id=c.id
              WHERE r.company_id=tenant AND NOT r.manager_id=ANY(c.path)
          ) SELECT 1 FROM chain WHERE id=applicant)
    ) candidate WHERE EXISTS(SELECT 1 FROM users WHERE company_id=tenant AND id=applicant AND status='ACTIVE')
    ORDER BY priority,id LIMIT 1
$$;
