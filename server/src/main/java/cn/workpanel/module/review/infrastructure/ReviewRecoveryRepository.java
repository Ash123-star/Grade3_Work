package cn.workpanel.module.review.infrastructure;

import cn.workpanel.core.Actor;
import cn.workpanel.core.ApiError;
import cn.workpanel.core.Db;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Repository;

@Repository
public class ReviewRecoveryRepository {
    private final Db db;
    private final String adminAccount;

    public ReviewRecoveryRepository(Db db, @Value("${app.admin-account:}") String adminAccount) {
        this.db = db;
        this.adminAccount = adminAccount;
    }

    public List<Map<String,Object>> due() {
        return db.rows("""
            SELECT * FROM review_requests WHERE status='PENDING' AND kind<>'LOG'
            AND approval_mode NOT IN ('TASK_RECIPIENT','FOUNDER_PEER')
            AND (routing_checked_at IS NULL OR routing_checked_at < now() - interval '1 minute')
            ORDER BY routing_checked_at NULLS FIRST,id LIMIT 64 FOR UPDATE SKIP LOCKED
            """);
    }

    public void checked(String id) {
        db.update("UPDATE review_requests SET routing_checked_at=now() WHERE id=?",id);
    }

    public void open(String id, int position, String cause) {
        db.update("""
            INSERT INTO review_routing_incidents(request_id,position,cause) VALUES (?,?,?)
            ON CONFLICT(request_id,position) DO NOTHING
            """,id,position,cause);
    }

    public void resolve(String id) {
        db.update("UPDATE review_routing_incidents SET resolved_at=now() WHERE request_id=? AND resolved_at IS NULL",id);
    }

    public void recordAssignment(String id, long position, Actor editor) {
        Db.conflict(db.update("""
            UPDATE review_steps SET recovery_source=?,recovery_actor=?
            WHERE request_id=? AND position=? AND state='PENDING'
            """,editor==null?"SCHEDULED":"CONFIGURATION",editor==null?null:editor.id(),id,position));
    }

    public List<String> recipients(String company, String applicant, boolean customer) {
        return db.rows("""
            SELECT id FROM users WHERE company_id=? AND id<>? AND status='ACTIVE' AND NOT must_change_password
            AND ((role='ADMIN' AND account=?) OR (? AND role='FOUNDER'))
            """,company,applicant,adminAccount,customer).stream().map(r->Db.str(r,"id")).toList();
    }

    public Map<String,Object> openIncidents(Actor a,int cursor,int limit) {
        if(!a.admin() || adminAccount.isBlank() || db.count("""
            SELECT count(*) FROM users WHERE company_id=? AND id=? AND account=? AND role='ADMIN'
            AND status='ACTIVE' AND NOT must_change_password
            """,a.company(),a.id(),adminAccount)!=1) throw ApiError.forbidden();
        String from="""
             FROM review_routing_incidents i JOIN review_requests r ON r.id=i.request_id
             JOIN users u ON u.company_id=r.company_id AND u.id=r.applicant_id
             WHERE r.company_id=? AND r.status='PENDING' AND i.resolved_at IS NULL
             """;
        var items=db.rows("SELECT r.id,r.kind,r.applicant_id,r.expected_version,u.name AS applicant_name,i.cause,i.opened_at\n"+from
                +" ORDER BY i.opened_at,r.id LIMIT ? OFFSET ?",a.company(),limit,cursor);
        return Map.of("items",items,"total",db.count("SELECT count(*)\n"+from,a.company()));
    }
}
