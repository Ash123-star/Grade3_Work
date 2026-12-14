package cn.workpanel.module.review.infrastructure;

import cn.workpanel.core.Actor;
import cn.workpanel.core.ApiError;
import cn.workpanel.core.Db;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;

@Repository
public class ReviewFallbackRepository {
    private final Db db;
    public ReviewFallbackRepository(Db db) { this.db = db; }

    public Map<String,Object> config(String company) {
        var rows = db.rows("""
            SELECT f.reviewer_id AS "reviewerId",u.name AS "reviewerName",f.version,f.updated_at
            FROM company_review_fallbacks f
            JOIN users u ON u.company_id=f.company_id AND u.id=f.reviewer_id
            WHERE f.company_id=?
            """, company);
        return rows.isEmpty() ? Map.of("reviewerId", "", "version", 0) : rows.getFirst();
    }

    public void save(String company, String reviewer, int version, String actor) {
        if (version == 0) {
            Db.conflict(db.update("""
                INSERT INTO company_review_fallbacks(company_id,reviewer_id,version,updated_by)
                VALUES (?,?,1,?)
                """, company, reviewer, actor));
        } else {
            Db.conflict(db.update("""
                UPDATE company_review_fallbacks SET reviewer_id=?,version=version+1,updated_by=?,updated_at=now()
                WHERE company_id=? AND version=?
                """, reviewer, actor, company, version));
        }
    }

    public void clear(String company, int version) {
        Db.conflict(db.update("DELETE FROM company_review_fallbacks WHERE company_id=? AND version=?", company, version));
    }

    public String configuredReviewer(String company, String applicant) {
        var rows = db.rows("""
            SELECT u.id FROM company_review_fallbacks f
            JOIN users u ON u.company_id=f.company_id AND u.id=f.reviewer_id
            WHERE f.company_id=? AND u.id<>? AND u.status='ACTIVE' AND NOT u.must_change_password
              AND (u.role IN ('ADMIN','FOUNDER','DIRECTOR','LEADER')
                OR u.business_position IN ('GENERAL_MANAGER','DEPUTY_GENERAL_MANAGER'))
            """, company, applicant);
        return rows.isEmpty() ? "" : Db.str(rows.getFirst(), "id");
    }

    public List<Map<String,Object>> candidates(String company, String applicant) {
        return db.rows("""
            SELECT id,name,role,business_position FROM users
            WHERE company_id=? AND id<>? AND status='ACTIVE' AND NOT must_change_password
              AND (role IN ('ADMIN','FOUNDER','DIRECTOR','LEADER')
                OR business_position IN ('GENERAL_MANAGER','DEPUTY_GENERAL_MANAGER'))
            ORDER BY name,id LIMIT 100
            """, company, applicant);
    }

    public boolean eligible(String company, String reviewer) {
        return db.count("""
            SELECT count(*) FROM users
            WHERE company_id=? AND id=? AND status='ACTIVE' AND NOT must_change_password
              AND (role IN ('ADMIN','FOUNDER','DIRECTOR','LEADER')
                OR business_position IN ('GENERAL_MANAGER','DEPUTY_GENERAL_MANAGER'))
            """, company, reviewer) > 0;
    }

    public void requireEligible(String company, String reviewer) {
        if (!eligible(company, reviewer)) throw ApiError.bad("INVALID_REVIEWER", "请选择本公司具有审核资格的在职账号");
    }

    public void audit(Actor actor, Map<String,Object> before, Map<String,Object> after, String reason) {
        db.audit(actor, "REVIEW_FALLBACK_UPDATED", "review-fallback:" + actor.company(), before, after, reason);
    }
}
