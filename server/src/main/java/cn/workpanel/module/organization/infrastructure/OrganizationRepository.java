package cn.workpanel.module.organization.infrastructure;

import cn.workpanel.core.Actor;
import cn.workpanel.core.Business;
import cn.workpanel.core.Db;
import org.springframework.stereotype.Repository;
import java.util.*;

/** 所有组织查询在数据库执行公司与当前角色范围过滤。 */
@Repository
public class OrganizationRepository {
    private final Db db;
    public OrganizationRepository(Db db) { this.db = db; }
    public Map<String, Object> user(String id, String company) { return db.one("SELECT * FROM users WHERE id=? AND company_id=?", id, company); }
    /** Only signed, current evidence for this employee can support reactivation. */
    public boolean hasReactivationProof(String company, String employee, boolean founder) {
        return !db.rows("""
            SELECT c.id FROM employee_contracts c
            JOIN employee_contract_versions v ON v.contract_id=c.id AND v.version=c.version
                AND v.original_id=c.attachment_id
            JOIN attachments f ON f.id=v.original_id AND f.company_id=c.company_id
            WHERE c.company_id=? AND c.employee_id=? AND c.status='SIGNED'
              AND c.signed_on IS NOT NULL AND c.proof_type=?
              AND (CURRENT_TIMESTAMP AT TIME ZONE 'Asia/Shanghai')::date BETWEEN c.starts_on AND c.ends_on
              AND f.storage_state='READY' AND f.contract_intake
              AND (CASE WHEN f.storage_provider='DATABASE' THEN octet_length(f.data) ELSE f.size_bytes END)>0
              AND NOT EXISTS (SELECT 1 FROM unsigned_contract_hashes h
                              WHERE h.company_id=c.company_id AND h.file_hash=f.file_hash)
            LIMIT 1 FOR SHARE OF c,f
            """, company, employee, founder ? "FOUNDER_APPOINTMENT" : "EMPLOYMENT_CONTRACT").isEmpty();
    }
    public List<Map<String, Object>> departments(String company) { return db.rows("SELECT id,name FROM departments WHERE company_id=? ORDER BY id", company); }
    public List<Map<String, Object>> treeDepartments(Actor actor) {
        return actor.global() ? db.rows("SELECT * FROM departments WHERE company_id=? ORDER BY id", actor.company())
            : db.rows("SELECT * FROM departments WHERE company_id=? AND id=? ORDER BY id", actor.company(), actor.department());
    }
    public List<Map<String, Object>> treeTeams(Actor actor) {
        if (actor.global()) return db.rows("SELECT * FROM teams WHERE company_id=? ORDER BY id", actor.company());
        if (actor.role().equals("DIRECTOR")) return db.rows("SELECT * FROM teams WHERE company_id=? AND department_id=? ORDER BY id", actor.company(), actor.department());
        return db.rows("SELECT * FROM teams WHERE company_id=? AND id=? ORDER BY id", actor.company(), actor.team());
    }
    public Map<String,Object> proposalPeople(String company,String search,int cursor,int limit) {
        String from=" FROM users u LEFT JOIN departments d ON d.company_id=u.company_id AND d.id=u.department_id LEFT JOIN teams tm ON tm.company_id=u.company_id AND tm.id=u.team_id WHERE u.company_id=? AND u.status='ACTIVE' AND (u.name ILIKE ? OR d.name ILIKE ? OR tm.name ILIKE ?)";
        String q="%"+search+"%";
        var items=db.rows("SELECT u.id,u.name,u.status,u.department_id,d.name department_name,u.team_id,tm.name team_name"+from+" ORDER BY u.name,u.id LIMIT ? OFFSET ?",company,q,q,q,limit,cursor);
        return Map.of("items",items,"nextCursor",Integer.toString(cursor+items.size()),"total",db.count("SELECT count(*)"+from,company,q,q,q));
    }
    public Map<String, Object> people(Actor actor, String search, boolean dispatch, int cursor, int limit) {
        var args = new ArrayList<Object>(List.of(actor.company())); args.addAll(Arrays.asList(actor.scopeArgs()));
        args.add("%" + search + "%"); args.add("%" + search + "%"); args.add("%" + search + "%");
        String where = "u.company_id=? AND (" + actor.userScope("u") + ") AND " + (dispatch ? "u.status='ACTIVE'" : "u.status<>'DISABLED'") + " AND (u.name ILIKE ? OR d.name ILIKE ? OR tm.name ILIKE ?)";
        long total = db.count("SELECT count(*) FROM users u LEFT JOIN departments d ON d.id=u.department_id AND d.company_id=u.company_id LEFT JOIN teams tm ON tm.id=u.team_id AND tm.company_id=u.company_id WHERE " + where, args.toArray());
        // The aggregation joins valid same-company participants already. Global readers need
        // no second correlated participant scan; restricted readers keep TaskAccess verbatim.
        var taskScope=actor.global()?new Business.Clause("t.company_id=?",List.of(actor.company())):Business.taskScope(actor);
        var pageArgs=new ArrayList<Object>(taskScope.args());
        pageArgs.addAll(args); pageArgs.add(limit); pageArgs.add(cursor);
        // 在同一请求的数据库快照中聚合，避免移动端逐人请求及重复参与记录放大计数。
        // 他人草稿不参与状态计算；所有任务同时受请求者的TaskAccess范围约束。
        String sql="WITH participant_summary AS MATERIALIZED (SELECT p.user_id,count(*) AS participating_count,count(*) FILTER (WHERE t.phase NOT IN ('ACCEPTED','ARCHIVED','WITHDRAWN')) AS active_count FROM tasks t JOIN task_participants p ON p.task_id=t.id AND p.company_id=t.company_id WHERE "+taskScope.sql()+" GROUP BY p.user_id) SELECT u.id,u.name,u.role,u.status,u.department_id,u.team_id,u.version,u.employment_start_date AS \"employmentStartDate\",d.name AS department,tm.name AS team_name,"
            +"u.job_title AS \"jobTitle\",u.business_position AS \"businessPosition\",u.department_id AS \"departmentId\",u.team_id AS \"teamId\",d.name AS \"departmentName\",tm.name AS \"teamName\","
            +"(u.status='ACTIVE') AS \"taskSelectable\",CASE WHEN d.id IS NULL THEN '[]'::jsonb WHEN tm.id IS NULL THEN jsonb_build_array(jsonb_build_object('id',d.id,'name',d.name,'kind','DEPARTMENT')) ELSE jsonb_build_array(jsonb_build_object('id',d.id,'name',d.name,'kind','DEPARTMENT'),jsonb_build_object('id',tm.id,'name',tm.name,'kind','TEAM')) END AS \"organizationPath\","
            +"COALESCE(summary.participating_count,0) AS \"participatingTaskCount\",COALESCE(summary.active_count,0) AS \"activeTaskCount\","
            +"(CURRENT_TIMESTAMP AT TIME ZONE 'Asia/Shanghai')::date AS \"summaryDate\","
            +"CASE WHEN u.status<>'ACTIVE' THEN 'UNKNOWN' WHEN EXISTS (SELECT 1 FROM daily_logs l WHERE l.company_id=u.company_id AND l.owner_id=u.id AND l.submitted AND l.business_date=(CURRENT_TIMESTAMP AT TIME ZONE 'Asia/Shanghai')::date) THEN 'SUBMITTED' ELSE 'MISSING' END AS \"todayLogStatus\" "
            +"FROM users u LEFT JOIN departments d ON d.id=u.department_id AND d.company_id=u.company_id "
            +"LEFT JOIN teams tm ON tm.id=u.team_id AND tm.company_id=u.company_id "
            +"LEFT JOIN participant_summary summary ON summary.user_id=u.id "
            +"WHERE "+where+" ORDER BY u.name,u.id LIMIT ? OFFSET ?";
        var items = db.rows(sql, pageArgs.toArray());
        items.forEach(cn.workpanel.core.EmployeePosition::enrich);
        return Map.of("items", items, "total", total, "nextCursor", String.valueOf((long) cursor + items.size()));
    }
    public void department(String id, String company) { db.one("SELECT id FROM departments WHERE id=? AND company_id=?", id, company); }
    public void team(String id, String company, Object department) { db.one("SELECT id FROM teams WHERE id=? AND company_id=? AND department_id=?", id, company, department); }
    public void lockCompany(String company) { db.one("SELECT id FROM companies WHERE id=? FOR UPDATE", company); }
    public void activeManager(String id, String company) { db.one("SELECT id FROM users WHERE id=? AND company_id=? AND status='ACTIVE'", id, company); }
    public String manager(String employee) {
        var rows = db.rows("SELECT manager_id FROM reporting_relations WHERE employee_id=?", employee);
        return rows.isEmpty() ? "" : Db.str(rows.getFirst(), "manager_id");
    }
    public long otherAdministrators(String company, String id) { return db.count("SELECT count(*) FROM users WHERE company_id=? AND role='ADMIN' AND status='ACTIVE' AND id<>?", company, id); }
    public Map<String, Object> policy(String company) { return db.one("SELECT version,review_policy FROM companies WHERE id=?", company); }
    public Map<String, Object> policyValues(String company) { return db.read(policy(company).get("review_policy")); }
    public Map<String, Object> unit(String kind, String id, String company) {
        if (!Set.of("departments", "teams").contains(kind)) throw cn.workpanel.core.ApiError.notFound();
        return db.one("SELECT * FROM " + kind + " WHERE id=? AND company_id=?", id, company);
    }
    public Map<String,Object> taskAudit(String company,String taskId,int cursor,int limit) {
        String from=" FROM audit_records a LEFT JOIN review_requests r ON r.id=a.object_id AND r.company_id=a.company_id AND r.kind IN ('TASK','TASK_REASSIGN','TASK_RESCHEDULE') LEFT JOIN tasks t ON t.id=a.object_id AND t.company_id=a.company_id LEFT JOIN users u ON u.id=a.actor_id AND u.company_id=a.company_id WHERE a.company_id=? AND (a.type LIKE 'TASK\\_%' ESCAPE '\\' OR r.id IS NOT NULL OR (a.type='REVISION_APPLIED' AND t.id IS NOT NULL))";
        var args=new ArrayList<Object>(); args.add(company);
        if(taskId!=null&&!taskId.isBlank()) { from+=" AND COALESCE(r.target_id,a.object_id)=?"; args.add(taskId.trim()); }
        long total=db.count("SELECT count(*)"+from,args.toArray());
        args.add(limit); args.add(cursor);
        var items=db.rows("SELECT a.*,u.name AS actor_name,COALESCE(r.target_id,a.object_id) AS task_id"+from+" ORDER BY a.id DESC LIMIT ? OFFSET ?",args.toArray());
        return Map.of("items",items,"total",total,"nextCursor",String.valueOf((long)cursor+items.size()));
    }
    public Map<String, Object> audit(String company, int cursor, int limit) {
        return Map.of("items", db.rows("SELECT a.*,u.name AS actor_name FROM audit_records a LEFT JOIN users u ON u.id=a.actor_id AND u.company_id=a.company_id WHERE a.company_id=? ORDER BY a.id DESC LIMIT ? OFFSET ?", company, limit, cursor),
            "total", db.count("SELECT count(*) FROM audit_records WHERE company_id=?", company), "nextCursor", String.valueOf((long) cursor + limit));
    }
}
