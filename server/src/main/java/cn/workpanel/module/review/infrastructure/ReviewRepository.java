package cn.workpanel.module.review.infrastructure;

import cn.workpanel.core.Actor;
import cn.workpanel.core.Db;
import cn.workpanel.core.Business;
import org.springframework.stereotype.Repository;
import java.util.Map;

/** 审核列表数据库范围：仅本公司本人申请或分配给本人的复核。 */
@Repository
public class ReviewRepository {
    private final Db db;
    public ReviewRepository(Db db) { this.db = db; }
    /** Reusable current review visibility; alias r, no notification-based grant. */
    public static Business.Clause readableScope(Actor actor) {
        return new Business.Clause("r.company_id=? AND ((r.applicant_id=? AND (r.kind<>'OFFLINE_DELIVERY' OR "+eligibleOfflineApplicant("r")+")) OR EXISTS (SELECT 1 FROM review_steps s JOIN users reviewer ON reviewer.id=s.reviewer_id AND reviewer.company_id=r.company_id WHERE s.request_id=r.id AND s.reviewer_id=? AND s.state<>'SUPERSEDED' AND "+validReviewer("r","reviewer")+"))", java.util.List.of(actor.company(),actor.id(),actor.id()));
    }
    public Map<String, Object> list(Actor actor, int cursor, int limit) {
        return list(actor,cursor,limit,"");
    }
    public Map<String,Object> list(Actor actor,int cursor,int limit,String crm){
        String where=readableScope(actor).sql();var args=new java.util.ArrayList<Object>(java.util.List.of(actor.company(),actor.id(),actor.id()));
        if(!crm.isEmpty()){
            if("all".equals(crm)&&"FOUNDER".equals(actor.role())){where="r.company_id=?";args.clear();args.add(actor.company());}
            else if("mine".equals(crm)){where+=" AND r.applicant_id=?";args.add(actor.id());}
            else if("assigned".equals(crm)){where+=" AND r.status='PENDING' AND EXISTS (SELECT 1 FROM review_steps rs WHERE rs.request_id=r.id AND rs.reviewer_id=? AND rs.state='PENDING')";args.add(actor.id());}
            else throw cn.workpanel.core.ApiError.bad("INVALID_FILTER","未知审核队列");
            where+=" AND r.kind IN ('CUSTOMER_ACCESS','CUSTOMER_UPDATE','CUSTOMER_ENTRY_UPDATE','CUSTOMER_FOLLOWUP')";
        }
        var pageArgs=new java.util.ArrayList<>(args);pageArgs.add(limit);pageArgs.add(cursor);
        var items=db.rows("SELECT r.id,r.kind,CASE WHEN r.kind='CUSTOMER_FOLLOWUP' THEN r.candidate->>'title' END title,r.target_id,r.applicant_id,u.name AS applicant_name,r.status,r.reason,r.expected_version,r.approval_mode,r.decision_source,r.created_at FROM review_requests r JOIN users u ON u.id=r.applicant_id AND u.company_id=r.company_id WHERE " + where + " ORDER BY r.created_at DESC,r.id LIMIT ? OFFSET ?",pageArgs.toArray());
        for(var item:items) {
            redactListReason(actor,item);
            var current=currentReviewerView(Db.str(item,"id")); item.put("reviewer_id",current.get("reviewer_id")); item.put("reviewer_name",current.get("reviewer_name")); item.put("reviewer_configured",!current.isEmpty());
        }
        return Map.of("items",items,"total", db.count("SELECT count(*) FROM review_requests r WHERE " + where,args.toArray()), "nextCursor", String.valueOf((long) cursor + items.size()));
    }

    /** Web 管理员当前待办：历史已决与目标员工版本失效的成员申请保留在数据库，但不占待办。 */
    public Map<String,Object> pendingList(Actor actor,int cursor,int limit) {
        String where=readableScope(actor).sql()+" AND r.status='PENDING' AND (r.kind<>'MEMBERSHIP' OR EXISTS (SELECT 1 FROM users tu WHERE tu.id=r.target_id AND tu.company_id=r.company_id AND tu.status='PENDING' AND tu.version=r.expected_version))";
        var items=db.rows("SELECT r.id,r.kind,CASE WHEN r.kind='CUSTOMER_FOLLOWUP' THEN r.candidate->>'title' END title,r.target_id,r.applicant_id,u.name AS applicant_name,r.status,r.reason,r.expected_version,r.approval_mode,r.decision_source,r.created_at FROM review_requests r JOIN users u ON u.id=r.applicant_id AND u.company_id=r.company_id WHERE "+where+" ORDER BY r.created_at DESC,r.id LIMIT ? OFFSET ?",actor.company(),actor.id(),actor.id(),limit,cursor);
        for(var item:items) { redactListReason(actor,item);var current=currentReviewerView(Db.str(item,"id"));item.put("reviewer_id",current.get("reviewer_id"));item.put("reviewer_name",current.get("reviewer_name"));item.put("reviewer_configured",!current.isEmpty()); }
        return Map.of("items",items,"total",db.count("SELECT count(*) FROM review_requests r WHERE "+where,actor.company(),actor.id(),actor.id()),"nextCursor",String.valueOf((long)cursor+items.size()));
    }
    private static void redactListReason(Actor viewer,Map<String,Object> item){
        if(!viewer.role().equals("FOUNDER") && viewer.id().equals(item.get("applicant_id"))
            && cn.workpanel.module.review.domain.ReviewPolicy.customerChange(item.get("kind")))item.put("reason",null);
    }

    public void create(String id,Actor a,String kind,String target,int version,Object before,Map<String,Object> candidate,String reason,String mode) {
        db.update("INSERT INTO review_requests(id,company_id,applicant_id,kind,target_id,expected_version,before_value,candidate,reason,approval_mode) VALUES (?,?,?,?,?,?,?::jsonb,?::jsonb,?,?)",id,a.company(),a.id(),kind,target,version,db.write(before),db.write(candidate),reason,mode);
    }
    public Map<String,Object> request(String company,String id,boolean lock) { return db.one("SELECT r.*,u.name AS applicant_name FROM review_requests r JOIN users u ON u.id=r.applicant_id AND u.company_id=r.company_id WHERE r.id=? AND r.company_id=?"+(lock?" FOR UPDATE OF r":""),id,company); }
    /** Read the relevant organization rows under a lock before materializing a proposal. */
    public Map<String,Object> proposalPerson(String company,String id) {
        return db.one("SELECT * FROM users WHERE company_id=? AND id=? AND status='ACTIVE' FOR SHARE",company,id);
    }
    public boolean targetManagesAuthority(String company,String target,String authority) {
        return Business.reportingAncestor(db,actor(company,target),authority);
    }
    public Actor actor(String company,String id) { return Actor.from(db.one("SELECT * FROM users WHERE id=? AND company_id=?",id,company)); }
    public void step(String id,String reviewer,Actor a,int position) { db.update("INSERT INTO review_steps(request_id,reviewer_id,applicant_id,position,company_id) VALUES (?,?,?,?,?)",id,reviewer,a.id(),position,a.company()); }
    public void assignedStep(String id,String reviewer,Actor applicant,int position,Actor editor) { db.update("INSERT INTO review_steps(request_id,reviewer_id,applicant_id,position,company_id,recovery_source,recovery_actor) VALUES (?,?,?,?,?,'CONFIGURATION',?)",id,reviewer,applicant.id(),position,applicant.company(),editor.id()); }
    public void fallback(String id,String reviewer) { db.update("UPDATE review_requests SET fallback_reviewer_id=? WHERE id=? AND status='PENDING'",reviewer,id); }
    public void clearFallback(String id) { db.update("UPDATE review_requests SET fallback_reviewer_id=NULL WHERE id=?",id); }
    public String fallbackReviewer(String id) {
        var rows=db.rows("SELECT fallback_reviewer_id FROM review_requests WHERE id=?",id);
        return rows.isEmpty()?"":Db.str(rows.getFirst(),"fallback_reviewer_id");
    }
    public java.util.List<String> pendingFallbackIds(String company) {
        return db.rows("""
            SELECT r.id FROM review_requests r
            WHERE r.company_id=? AND r.status='PENDING' AND r.approval_mode='DIRECT_MANAGER'
              AND r.kind NOT IN ('LOG','MEMBERSHIP','OFFLINE_DELIVERY','CUSTOMER_ACCESS','CUSTOMER_UPDATE','CUSTOMER_ENTRY_UPDATE')
              AND (r.fallback_reviewer_id IS NOT NULL OR NOT EXISTS (
                  SELECT 1 FROM review_steps s WHERE s.request_id=r.id AND s.state='PENDING'))
            ORDER BY r.id
            """,company).stream().map(r->Db.str(r,"id")).toList();
    }
    public String directManager(String company,String applicant) {
        if(db.count("WITH RECURSIVE chain(id,path,cycle) AS (SELECT manager_id,ARRAY[employee_id,manager_id],employee_id=manager_id FROM reporting_relations WHERE company_id=? AND employee_id=? UNION ALL SELECT r.manager_id,c.path||r.manager_id,r.manager_id=ANY(c.path) FROM reporting_relations r JOIN chain c ON r.employee_id=c.id WHERE r.company_id=? AND NOT c.cycle) SELECT count(*) FROM chain WHERE cycle",company,applicant,company)>0) return "";
        var rows=db.rows("SELECT m.id FROM reporting_relations r JOIN users e ON e.id=r.employee_id AND e.company_id=r.company_id AND e.status='ACTIVE' JOIN users m ON m.id=r.manager_id AND m.company_id=r.company_id AND m.status='ACTIVE' AND NOT m.must_change_password WHERE r.company_id=? AND r.employee_id=? AND r.manager_id<>r.employee_id",company,applicant);
        return rows.isEmpty()?"":Db.str(rows.getFirst(),"id");
    }
    public String membershipReviewer(String company,String applicant) {
        var rows=db.rows("SELECT id FROM users WHERE company_id=? AND status='ACTIVE' AND NOT must_change_password AND role='ADMIN' AND company_reviewer=true AND id<>? ORDER BY id LIMIT 1",company,applicant);
        return rows.isEmpty()?"":Db.str(rows.getFirst(),"id");
    }
    /** 公司内仍待审的非日志申请，按 id 排序以固定加锁顺序。 */
    public java.util.List<String> pendingIds(String company) {
        return db.rows("SELECT id FROM review_requests WHERE company_id=? AND status='PENDING' AND kind<>'LOG' ORDER BY id",company).stream().map(r->Db.str(r,"id")).toList();
    }
    /** 锁定仍待审的申请；正被其他事务决定或改派的申请跳过，由该事务按最新关系处理。 */
    public Map<String,Object> lockPending(String company,String id) {
        var rows=db.rows("SELECT * FROM review_requests WHERE id=? AND company_id=? AND status='PENDING' FOR UPDATE SKIP LOCKED",id,company);
        return rows.isEmpty()?null:rows.getFirst();
    }
    public void mode(String id,String mode) { db.update("UPDATE review_requests SET approval_mode=? WHERE id=? AND status='PENDING'",mode,id); }
    public java.util.List<Map<String,Object>> steps(String id) { return db.rows("SELECT s.*,u.name AS reviewer_name FROM review_steps s LEFT JOIN users u ON u.id=s.reviewer_id AND u.company_id=s.company_id WHERE s.request_id=? ORDER BY s.position",id); }
    public java.util.List<Map<String,Object>> pending(String id) { return db.rows("SELECT * FROM review_steps WHERE request_id=? AND state='PENDING' ORDER BY position LIMIT 1",id); }
    private static String eligibleOfflineApplicant(String request) {
        return "EXISTS (SELECT 1 FROM users applicant WHERE applicant.id="+request+".applicant_id AND applicant.company_id="+request+".company_id AND applicant.role IN ('ADMIN','FOUNDER') AND applicant.status='ACTIVE' AND NOT applicant.must_change_password)";
    }
    private static String offlineSelection(String request) {
        return """
            (SELECT op.id FROM users op
             WHERE op.company_id=%1$s.company_id AND op.id<>%1$s.applicant_id
               AND op.role IN ('ADMIN','FOUNDER') AND op.status='ACTIVE' AND NOT op.must_change_password
             ORDER BY EXISTS(SELECT 1 FROM reporting_relations rel WHERE rel.company_id=op.company_id
               AND rel.employee_id=%1$s.applicant_id AND rel.manager_id=op.id) DESC,
               (op.role='FOUNDER') DESC, op.id LIMIT 1)
            """.formatted(request);
    }
    public String offlineReviewer(String company,String id) {
        return Db.str(db.one("SELECT "+offlineSelection("r")+" AS reviewer FROM review_requests r WHERE r.company_id=? AND r.id=?",company,id),"reviewer");
    }
    public String customerReviewer(String id){
        return Db.str(db.one("SELECT reviewer_id FROM customer_review_routes WHERE request_id=?",id),"reviewer_id");
    }
    public void lockCustomerDecision(String company,String id){
        var targets=db.rows("SELECT target_id FROM review_requests WHERE company_id=? AND id=? AND kind IN ('CUSTOMER_ACCESS','CUSTOMER_UPDATE','CUSTOMER_ENTRY_UPDATE','CUSTOMER_FOLLOWUP')",company,id);
        if(targets.isEmpty())return;
        // Match profile writers: company uniqueness lock, then customer, then request.
        db.one("SELECT pg_advisory_xact_lock(hashtextextended(?,0))","customer-profile:"+company);
        db.one("SELECT id FROM customers WHERE company_id=? AND id=? FOR UPDATE",company,targets.getFirst().get("target_id"));
    }
    public void releaseFollowup(String company,String id){
        db.update("DELETE FROM customer_progress_pending_attachments WHERE company_id=? AND review_request_id=?",company,id);
    }
    public java.util.List<Map<String,Object>> pendingCustomerRequests(String company,String customer){
        return db.rows("SELECT * FROM review_requests WHERE company_id=? AND target_id=? AND kind IN ('CUSTOMER_ACCESS','CUSTOMER_UPDATE','CUSTOMER_ENTRY_UPDATE') AND status='PENDING' ORDER BY id FOR UPDATE SKIP LOCKED",company,customer);
    }
    private static String validReviewer(String request,String user) {
        String cycle="NOT EXISTS (WITH RECURSIVE chain(id,path,cycle) AS (SELECT manager_id,ARRAY[employee_id,manager_id],employee_id=manager_id FROM reporting_relations WHERE company_id="+request+".company_id AND employee_id="+request+".applicant_id UNION ALL SELECT rr.manager_id,c.path||rr.manager_id,rr.manager_id=ANY(c.path) FROM reporting_relations rr JOIN chain c ON rr.employee_id=c.id WHERE rr.company_id="+request+".company_id AND NOT c.cycle) SELECT 1 FROM chain WHERE cycle)";
        String offline=request+".kind='OFFLINE_DELIVERY' AND "+user+".role IN ('ADMIN','FOUNDER') AND ("+request+".status<>'PENDING' OR ("+eligibleOfflineApplicant(request)+" AND "+user+".id="+offlineSelection(request)+"))";
        String customer=request+".kind IN ('CUSTOMER_ACCESS','CUSTOMER_UPDATE','CUSTOMER_ENTRY_UPDATE')";
        String routed="EXISTS (SELECT 1 FROM customer_review_routes route WHERE route.request_id="+request+".id AND route.reviewer_id="+user+".id)";
        return user+".status='ACTIVE' AND NOT "+user+".must_change_password AND "+user+".id<>"+request+".applicant_id AND CASE WHEN "+customer+" THEN "+routed+" ELSE (("+offline+") OR ("+request+".approval_mode='DIRECT_MANAGER' AND "+request+".fallback_reviewer_id="+user+".id) OR ("+request+".kind='MEMBERSHIP' AND "+user+".role='ADMIN' AND "+user+".company_reviewer) OR ("+request+".approval_mode='FOUNDER_PEER' AND "+request+".kind<>'OFFLINE_DELIVERY' AND "+user+".role='FOUNDER') OR ("+request+".kind='TASK_CREATE' AND "+request+".approval_mode='TASK_RECIPIENT' AND jsonb_exists("+request+".candidate->'participants',"+user+".id)) OR ("+request+".kind NOT IN ('MEMBERSHIP','OFFLINE_DELIVERY') AND "+request+".approval_mode NOT IN ('FOUNDER_PEER','TASK_RECIPIENT') AND "+cycle+" AND EXISTS (SELECT 1 FROM reporting_relations relation JOIN users applicant ON applicant.id=relation.employee_id AND applicant.company_id=relation.company_id AND applicant.status='ACTIVE' WHERE relation.company_id="+request+".company_id AND relation.employee_id="+request+".applicant_id AND relation.manager_id="+user+".id))) END";
    }
    public Map<String,Object> currentReviewerView(String id) { var rows=db.rows("SELECT s.reviewer_id,u.name AS reviewer_name FROM review_steps s JOIN users u ON u.id=s.reviewer_id AND u.company_id=s.company_id JOIN review_requests r ON r.id=s.request_id WHERE s.request_id=? AND r.status='PENDING' AND s.state='PENDING' AND "+validReviewer("r","u")+" ORDER BY s.position LIMIT 1",id); return rows.isEmpty()?Map.of():rows.getFirst(); }
    public boolean canReadAssigned(String id,String actor) { return db.count("SELECT count(*) FROM review_steps s JOIN review_requests r ON r.id=s.request_id JOIN users u ON u.id=s.reviewer_id AND u.company_id=r.company_id WHERE s.request_id=? AND s.reviewer_id=? AND s.state<>'SUPERSEDED' AND "+validReviewer("r","u"),id,actor)>0; }
    public long lastPosition(String id) { Object value=db.rows("SELECT max(position) AS value FROM review_steps WHERE request_id=?",id).getFirst().get("value"); return value==null?0:((Number)value).longValue(); }
    public void supersedePending(String id,String reason) { db.update("UPDATE review_steps SET state='SUPERSEDED',reason=?,decided_at=now() WHERE request_id=? AND state='PENDING'",reason,id); }
    /** 仅更新仍待审的步骤/申请；影响行数不为1说明已被并发处理，返回409并回滚。 */
    public void decideStep(Object id,boolean approve,String reason) { Db.conflict(db.update("UPDATE review_steps SET state=?,reason=?,decided_at=now() WHERE id=? AND state='PENDING'",approve?"APPROVED":"REJECTED",reason,id)); }
    public void status(String id,String status,String decisionSource) { Db.conflict(db.update("UPDATE review_requests SET status=?,decision_source=? WHERE id=? AND status='PENDING'",status,decisionSource,id)); }
    public Map<String,Object> json(Object value) { return db.read(value); }
    /** Called only after review access validation; references never affect approval inputs. */
    public Map<String,Object> displayReferences(String company,Object before,Object candidate) {
        return new ReviewDisplayReferences(db).resolve(company,before,candidate);
    }
    public void audit(Actor a,String type,String id,Object before,Object after,String reason) { db.audit(a,type,id,before,after,reason); }
    public String customerDisplay(Actor a,String id){
        var rows=db.rows("""
            SELECT name FROM customers c WHERE c.company_id=? AND c.id=? AND (? OR EXISTS(
                SELECT 1 FROM effective_customer_grants g WHERE g.company_id=c.company_id AND g.customer_id=c.id AND g.recipient_id=? AND g.resource='field:name'))
            """,a.company(),id,"FOUNDER".equals(a.role()),a.id());
        return rows.isEmpty()?"客户 #"+id:Db.str(rows.getFirst(),"name");
    }
    public java.util.Set<String> customerGrants(Actor a,String id){
        return db.rows("SELECT resource FROM effective_customer_grants WHERE company_id=? AND customer_id=? AND recipient_id=?",a.company(),id,a.id())
            .stream().map(r->Db.str(r,"resource")).collect(java.util.stream.Collectors.toSet());
    }
    public void customerApproved(Actor approver,Map<String,Object> row){
        String id=Db.str(row,"id"),customer=Db.str(row,"target_id");
        var metadata=Map.of("reviewId",id,"customerId",customer,"applicantId",row.get("applicant_id"),"approverId",approver.id());
        var after=new java.util.LinkedHashMap<String,Object>(metadata);after.put("revision",row.get("candidate"));
        db.audit(approver,"CUSTOMER_CHANGE_APPROVED",customer,row.get("before_value"),after,Db.str(row,"reason"));
        db.update("""
            INSERT INTO outbox_events(id,company_id,recipient_id,type,object_id,body,dedup_key)
            SELECT gen_random_uuid()::text,company_id,id,'CUSTOMER_CHANGE_APPROVED',?,?::jsonb,'customer-approved:'||?||':'||id FROM users
            WHERE company_id=? AND status='ACTIVE' AND role='FOUNDER' ON CONFLICT(dedup_key) DO NOTHING
            """,customer,db.write(metadata),id,approver.company());
    }
    public void notify(Actor a,String recipient,String type,String id,String dedup) {
        db.notify(a,recipient,type,id,dedup);
        if(type.equals("REVIEW_PENDING")) {
            var step=db.one("SELECT id FROM review_steps WHERE request_id=? AND reviewer_id=? AND state='PENDING' ORDER BY position LIMIT 1",id,recipient);
            db.update("UPDATE outbox_events SET body=?::jsonb WHERE dedup_key=? AND delivered_at IS NULL",db.write(Map.of("reviewStepId",step.get("id"))),dedup);
        }
    }
}
