package cn.workpanel.module.review.infrastructure;

import cn.workpanel.core.*;
import org.springframework.stereotype.Repository;
import java.util.*;

@Repository
public class ReviewFallbackRepository {
    private final Db db;
    public ReviewFallbackRepository(Db db){this.db=db;}
    public Map<String,Object> get(Actor actor,String applicant) {
        db.one("SELECT id FROM users WHERE company_id=? AND id=?",actor.company(),applicant);
        var rows=db.rows("SELECT reviewer_id AS \"reviewerId\",version FROM review_fallbacks WHERE company_id=? AND applicant_id=?",actor.company(),applicant);
        return rows.isEmpty()?Map.of("reviewerId","","version",0):rows.getFirst();
    }
    public void lock(Actor actor,String applicant,String reviewer) {
        for(String id:new TreeSet<>(List.of(actor.id(),applicant,reviewer.isBlank()?applicant:reviewer)))
            db.one("SELECT id FROM users WHERE company_id=? AND id=? FOR SHARE",actor.company(),id);
        if(!reviewer.isBlank()) {
            var rows=db.rows("SELECT id FROM users WHERE company_id=? AND id=? AND (role IN ('FOUNDER','DIRECTOR','LEADER') OR business_position IN ('GENERAL_MANAGER','DEPUTY_GENERAL_MANAGER')) AND status='ACTIVE' AND NOT must_change_password",actor.company(),reviewer);
            if(rows.isEmpty()||reviewer.equals(applicant))throw ApiError.bad("INVALID_REVIEWER","请选择本公司有效管理人员，不能选择申请人本人");
            if(db.count("""
                WITH RECURSIVE chain(id,path) AS (
                  SELECT manager_id,ARRAY[employee_id,manager_id] FROM reporting_relations WHERE company_id=? AND employee_id=?
                  UNION ALL SELECT r.manager_id,c.path||r.manager_id FROM reporting_relations r JOIN chain c ON r.employee_id=c.id
                  WHERE r.company_id=? AND NOT r.manager_id=ANY(c.path)) SELECT count(*) FROM chain WHERE id=?
                """,actor.company(),reviewer,actor.company(),applicant)>0)
                throw ApiError.bad("INVALID_REVIEWER","不能指定申请人的下属作为后备审核人");
        }
    }
    public void save(Actor actor,String applicant,String reviewer,int version,String reason) {
        int written=version==0?db.update("INSERT INTO review_fallbacks(company_id,applicant_id,reviewer_id,version) VALUES (?,?,NULLIF(?,''),1) ON CONFLICT DO NOTHING",actor.company(),applicant,reviewer)
            :db.update("UPDATE review_fallbacks SET reviewer_id=NULLIF(?,''),version=version+1 WHERE company_id=? AND applicant_id=? AND version=?",reviewer,actor.company(),applicant,version);
        Db.conflict(written);
        db.audit(actor,"REVIEW_FALLBACK_CONFIGURED",applicant,Map.of("version",version),Map.of("version",version+1,"reviewerId",reviewer),reason);
    }
}
