package cn.workpanel.module.organization.infrastructure;

import cn.workpanel.core.Actor;
import cn.workpanel.core.ApiError;
import cn.workpanel.core.Db;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Repository
public class HrRepository {
    private final Db db;

    public HrRepository(Db db) {
        this.db = db;
    }

    public void lockEmployee(String company, String id, boolean exclusive) {
        db.one("SELECT id FROM users WHERE company_id=? AND id=?" + (exclusive ? " FOR UPDATE" : " FOR SHARE"),
            company, id);
    }

    public Map<String, Object> employeeAccount(String company, String employee) {
        return db.one("SELECT role,status FROM users WHERE company_id=? AND id=?", company, employee);
    }

    public void disableEmployee(String company, String employee) {
        Db.conflict(db.update("""
            UPDATE users SET status='DISABLED',version=version+1
            WHERE company_id=? AND id=? AND status='ACTIVE'
            """, company, employee));
        db.update("DELETE FROM sessions WHERE user_id=?", employee);
    }

    public List<Map<String, Object>> people(Actor actor, int cursor, int limit) {
        return db.rows("""
            SELECT u.id,u.name,u.department_id,dep.name department_name,u.team_id,tm.name team_name,u.business_position,u.status,
              u.id=? AS is_admin,COALESCE(d.duties,'') duties,COALESCE(d.version,0) duties_version,
              COALESCE(es.monthly_salary::text,'') salary,COALESCE(es.version,0) salary_version,
              draft.version AS contract_draft_version,draft.status AS contract_draft_status,
              draft.title AS contract_draft_title,draft.starts_on AS contract_draft_starts_on,
              draft.ends_on AS contract_draft_ends_on,draft.contract_id AS contract_draft_contract_id,
              CASE WHEN u.id=? THEN 'MANAGE' ELSE 'NONE' END access,0 AS grant_version
            FROM users u
            LEFT JOIN departments dep ON dep.id=u.department_id AND dep.company_id=u.company_id
            LEFT JOIN teams tm ON tm.id=u.team_id AND tm.company_id=u.company_id
            LEFT JOIN employee_duties d ON d.company_id=u.company_id AND d.employee_id=u.id
            LEFT JOIN employee_salaries es ON es.company_id=u.company_id AND es.employee_id=u.id
            LEFT JOIN employee_contract_drafts draft ON draft.company_id=u.company_id AND draft.employee_id=u.id
            WHERE u.company_id=? ORDER BY u.name,u.id LIMIT ? OFFSET ?
            """, actor.id(), actor.id(), actor.company(), limit, cursor);
    }

    public int saveDuties(String company, String employee, String duties, int version) {
        return version == 0
            ? db.update("INSERT INTO employee_duties(company_id,employee_id,duties) VALUES (?,?,?) ON CONFLICT DO NOTHING",
                company, employee, duties)
            : db.update("UPDATE employee_duties SET duties=?,version=version+1 WHERE company_id=? AND employee_id=? AND version=?",
                duties, company, employee, version);
    }

    /** 手工更新员工月薪；version=0 时首次建档，旧版本返回空由应用层转换为冲突。 */
    public Map<String,Object> saveSalary(String company, String employee, String monthlySalary, int version, String actor) {
        var row = version == 0
            ? db.rows("""
                INSERT INTO employee_salaries(company_id,employee_id,monthly_salary,version,updated_by,updated_at)
                VALUES (?,?,?::numeric,1,?,now())
                ON CONFLICT (company_id,employee_id) DO NOTHING
                RETURNING version,monthly_salary::text AS salary
                """, company, employee, monthlySalary, actor)
            : db.rows("""
                UPDATE employee_salaries SET monthly_salary=?::numeric,version=version+1,updated_by=?,updated_at=now()
                WHERE company_id=? AND employee_id=? AND version=?
                RETURNING version,monthly_salary::text AS salary
                """, monthlySalary, actor, company, employee, version);
        if (row.isEmpty()) return Map.of();
        int next = ((Number) row.getFirst().get("version")).intValue();
        db.update("""
            INSERT INTO employee_salary_versions(company_id,employee_id,version,monthly_salary,changed_by,reason)
            VALUES (?,?,?,?::numeric,?,?)
            ON CONFLICT (company_id,employee_id,version) DO NOTHING
            """, company, employee, next, monthlySalary, actor, version == 0 ? "员工个人资料录入" : "员工个人资料更新");
        return Map.of("monthlySalary", row.getFirst().get("salary").toString(), "version", next);
    }

    public Map<String, Object> contract(Actor actor, String id, boolean lock) {
        return db.one("SELECT * FROM employee_contracts WHERE company_id=? AND id=?" + (lock ? " FOR UPDATE" : ""),
            actor.company(), id);
    }

    public Map<String,Object> contracts(Actor actor,String employee,String search,String filter,int cursor,int limit,LocalDate today){
        String condition=switch(filter){
            case "ACTIVE" -> " AND c.status='SIGNED' AND d.day BETWEEN c.starts_on AND c.ends_on";
            case "EXPIRING" -> " AND c.status='SIGNED' AND c.ends_on BETWEEN d.day AND d.day+60";
            case "EXPIRED" -> " AND c.status='SIGNED' AND c.ends_on<d.day";
            case "TERMINATED" -> " AND c.status='TERMINATED'";
            case "HISTORY" -> """
                 AND (SELECT count(*) FROM employee_contract_versions v
                      JOIN attachments f ON f.company_id=c.company_id AND f.id=v.original_id
                      WHERE v.contract_id=c.id AND f.storage_state='READY'
                        AND (CASE WHEN f.storage_provider='DATABASE' THEN octet_length(f.data)
                                  ELSE f.size_bytes END)>0) >= 2
                """;
            case "" -> "";
            default -> throw ApiError.bad("INVALID_FILTER","合同状态筛选无效");
        };
        String from="""
             FROM employee_contracts c JOIN users u ON u.id=c.employee_id AND u.company_id=c.company_id
             CROSS JOIN (SELECT ?::date AS day) d
             WHERE c.company_id=? AND (?='' OR c.employee_id=?)
             AND (strpos(lower(u.name),lower(?))>0 OR strpos(lower(c.title),lower(?))>0)
            """+condition;
        var items=db.rows("""
            SELECT c.*,u.name employee_name,c.monthly_salary::text AS "monthlySalary",
              (c.ends_on-d.day) AS "remainingDays",
              CASE WHEN c.status='TERMINATED' THEN 'TERMINATED'
                   WHEN c.status<>'SIGNED' THEN 'PENDING'
                   WHEN c.starts_on>d.day THEN 'NOT_STARTED'
                   WHEN c.ends_on<d.day THEN 'EXPIRED'
                   WHEN c.ends_on<=d.day+30 THEN 'URGENT'
                   WHEN c.ends_on<=d.day+60 THEN 'SOON'
                   ELSE 'ACTIVE' END AS "expiryLevel"
            """+from+" ORDER BY c.created_at DESC,c.id LIMIT ? OFFSET ?",
            today,actor.company(),employee,employee,search,search,limit,cursor);
        return Map.of("items",items,"total",db.count("SELECT count(*)"+from,today,actor.company(),employee,employee,search,search));
    }

    public void createSignedContract(Actor actor, String id, String employee, String title, LocalDate start,
                                     LocalDate end, String attachment, LocalDate signedOn, String monthlySalary) {
        db.update("""
            INSERT INTO employee_contracts(id,company_id,employee_id,title,starts_on,ends_on,attachment_id,created_by,status,signed_on,monthly_salary,proof_type)
            SELECT ?,?,?,?,?,?,?,?,'SIGNED',?,?::numeric,CASE WHEN role='FOUNDER' THEN 'FOUNDER_APPOINTMENT' ELSE 'EMPLOYMENT_CONTRACT' END
            FROM users WHERE company_id=? AND id=?
            """, id, actor.company(), employee, title, start, end, attachment, actor.id(), signedOn,monthlySalary,actor.company(),employee);
    }

    public void lockRelatedDraft(Actor actor,String id){
        db.rows("SELECT employee_id FROM employee_contract_drafts WHERE company_id=? AND contract_id=? FOR UPDATE",actor.company(),id);
    }
    public void endRelatedDraft(Actor actor,String id,LocalDate day,String reason){
        db.update("""
            UPDATE employee_contract_drafts SET status='TERMINATED',terminated_at=now(),terminated_by=?,
                termination_reason=?,termination_effective_on=?,version=version+1
            WHERE company_id=? AND contract_id=? AND status='SIGNED'
            """,actor.id(),reason,day,actor.company(),id);
    }
    public int terminateContract(Actor actor, String id, String reason, LocalDate effectiveOn) {
        return db.update("""
            UPDATE employee_contracts SET status='TERMINATED',terminated_at=now(),termination_reason=?,termination_effective_on=?,version=version+1
            WHERE company_id=? AND id=? AND status='SIGNED'
            """, reason, effectiveOn, actor.company(), id);
    }

    public int updateContract(Actor actor, String id, String employee, String title, LocalDate start,
                              LocalDate end, int version, String attachment, LocalDate signedOn, String monthlySalary) {
        return db.update("""
            UPDATE employee_contracts SET title=?,starts_on=?,ends_on=?,attachment_id=?,signed_on=?,monthly_salary=?::numeric,version=version+1
            WHERE company_id=? AND id=? AND employee_id=? AND version=? AND status='SIGNED'
            """,title,start,end,attachment,signedOn,monthlySalary,actor.company(),id,employee,version);
    }

    /** 合同归档/修订同步当前薪资；金额未变化时不产生新版本。 */
    public boolean syncSalary(Actor actor,String employee,String monthlySalary,String reason){
        var saved=db.rows("""
            INSERT INTO employee_salaries(company_id,employee_id,monthly_salary,version,updated_by,updated_at)
            VALUES (?,?,?::numeric,1,?,now())
            ON CONFLICT (company_id,employee_id) DO UPDATE
              SET monthly_salary=excluded.monthly_salary,version=employee_salaries.version+1,
                  updated_by=excluded.updated_by,updated_at=now()
              WHERE employee_salaries.monthly_salary IS DISTINCT FROM excluded.monthly_salary
            RETURNING version
            """,actor.company(),employee,monthlySalary,actor.id());
        if(saved.isEmpty())return false;
        int version=((Number)saved.getFirst().get("version")).intValue();
        db.update("""
            INSERT INTO employee_salary_versions(company_id,employee_id,version,monthly_salary,changed_by,reason)
            VALUES (?,?,?,?::numeric,?,?)
            """,actor.company(),employee,version,monthlySalary,actor.id(),reason);
        db.audit(actor,"EMPLOYEE_SALARY_SYNCED",employee,null,Map.of("monthlySalary",monthlySalary,"version",version,"source","CONTRACT"),reason);
        return true;
    }

    public List<String> recipients(String contract) {
        return db.rows("SELECT user_id FROM contract_recipients WHERE contract_id=? ORDER BY user_id", contract)
            .stream().map(row -> Db.str(row, "user_id")).toList();
    }

    public void replaceRecipients(String contract, Set<String> recipients) {
        db.update("DELETE FROM contract_recipients WHERE contract_id=?", contract);
        for (String user : recipients)
            db.update("INSERT INTO contract_recipients(contract_id,user_id) VALUES (?,?)", contract, user);
    }

    public List<Map<String, Object>> versions(String contract) {
        return db.rows("""
            SELECT v.version,v.snapshot,v.changed_by,v.changed_at,v.pdf_id IS NOT NULL AS "hasPdf",
                CASE WHEN f.id IS NULL OR f.storage_state<>'READY' OR
                         COALESCE(CASE WHEN f.storage_provider='DATABASE' THEN octet_length(f.data)
                                       ELSE f.size_bytes END,0)=0 THEN 'MISSING'
                     WHEN f.content_type='text/plain' THEN 'LEGACY_TEXT'
                     WHEN EXISTS(SELECT 1 FROM employee_contract_versions older WHERE older.contract_id=v.contract_id
                       AND older.version<v.version AND older.original_id=v.original_id) THEN 'SHARED_ORIGINAL'
                     ELSE 'AVAILABLE' END AS "originalState"
            FROM employee_contract_versions v JOIN employee_contracts c ON c.id=v.contract_id
            LEFT JOIN attachments f ON f.id=v.original_id AND f.company_id=c.company_id
            WHERE v.contract_id=? ORDER BY v.version DESC
            """, contract);
    }

    public Map<String,Object> original(Actor actor,String contract,int version,boolean pdf) {
        return db.one("""
            SELECT f.* FROM employee_contract_versions v
            JOIN employee_contracts c ON c.id=v.contract_id
            JOIN attachments f ON f.company_id=c.company_id AND f.id=CASE WHEN ? THEN v.pdf_id ELSE v.original_id END
            WHERE c.company_id=? AND c.id=? AND v.version=? AND f.storage_state='READY'
            """,pdf,actor.company(),contract,version);
    }

    public void saveVersion(Actor actor, String id, int version, Map<String, Object> snapshot) {
        String original=Db.required(snapshot,"attachment_id");
        String pdf=Db.str(snapshot,"pdfId");
        Db.conflict(db.update("""
            INSERT INTO employee_contract_versions(contract_id,version,snapshot,changed_by,original_id,pdf_id)
            SELECT ?,?,?::jsonb,?,f.id,CASE WHEN f.content_type='application/pdf' THEN f.id ELSE coalesce(nullif(?,''),
                (SELECT pdf_id FROM employee_contract_versions WHERE contract_id=? AND original_id=f.id ORDER BY version DESC LIMIT 1)) END
            FROM attachments f WHERE f.company_id=? AND f.id=?
            """,id,version,db.write(snapshot),actor.id(),pdf,id,actor.company(),original));
    }

    public Map<String,Object> requireOriginal(Actor actor,String employee,String attachment,boolean intake) {
        var file=db.one("""
            SELECT * FROM attachments WHERE id=? AND company_id=? AND owner_id=?
              AND storage_state='READY' AND contract_intake AND task_id IS NULL AND expires_at IS NULL FOR UPDATE
            """,attachment,actor.company(),actor.id());
        if(!intake && !employee.equals(file.get("signed_for")) && db.count("""
            SELECT count(*) FROM signed_original_previews WHERE company_id=? AND employee_id=? AND original_id=?
            """,actor.company(),employee,attachment)==0)
            throw ApiError.bad("INVALID_EMPLOYEE","请上传该员工本人的签署件");
        String hash=Db.required(file,"file_hash");
        // Serialize different uploads of identical bytes, including two concurrent batch submissions.
        db.one("SELECT pg_advisory_xact_lock(hashtextextended(?,0)) IS NULL AS locked",actor.company()+":"+hash);
        assertFreshOriginal(actor.company(),hash);
        return file;
    }

    /** 合同入职提交前先核验原件，避免已创建员工或资料后才因重复文件回滚。 */
    public void assertAvailableOriginal(Actor actor,String attachment) {
        var file=db.one("""
            SELECT * FROM attachments WHERE id=? AND company_id=? AND owner_id=?
              AND storage_state='READY' AND contract_intake AND task_id IS NULL AND expires_at IS NULL FOR UPDATE
            """,attachment,actor.company(),actor.id());
        String hash=Db.required(file,"file_hash");
        db.one("SELECT pg_advisory_xact_lock(hashtextextended(?,0)) IS NULL AS locked",actor.company()+":"+hash);
        assertFreshOriginal(actor.company(),hash);
    }

    private void assertFreshOriginal(String company,String hash) {
        if(hash.equals("b5de5d4940fed33a1d3816ced0a40a5452e5e436830fbc34b0a817a23e280c58"))
            throw ApiError.bad("DUPLICATE_ORIGINAL","该文件是系统生成的未签署合同模板，请上传双方签署后的正式合同");
        if(db.count("SELECT count(*) FROM unsigned_contract_hashes WHERE company_id=? AND file_hash=?",company,hash)>0)
            throw ApiError.bad("DUPLICATE_ORIGINAL","该文件仍是未签署的合同稿，请上传双方签署后的正式合同");
        var archived=db.rows("""
            SELECT * FROM (
                SELECT CASE WHEN u.name IS NULL OR u.name='' THEN '该员工' ELSE '员工“'||u.name||'”' END AS who,c.title
                FROM employee_contracts c
                JOIN attachments f ON f.company_id=c.company_id AND f.id=c.attachment_id
                LEFT JOIN users u ON u.company_id=c.company_id AND u.id=c.employee_id
                WHERE c.company_id=? AND f.file_hash=?
                UNION ALL
                SELECT CASE WHEN u.name IS NULL OR u.name='' THEN '该员工' ELSE '员工“'||u.name||'”' END AS who,c.title
                FROM employee_contract_versions v
                JOIN employee_contracts c ON c.id=v.contract_id AND c.company_id=?
                JOIN attachments f ON f.company_id=c.company_id AND f.id IN (v.original_id,v.pdf_id)
                LEFT JOIN users u ON u.company_id=c.company_id AND u.id=c.employee_id
                WHERE c.company_id=? AND f.file_hash=?
            ) x LIMIT 1
            """,company,hash,company,company,hash);
        if(!archived.isEmpty())
            throw ApiError.bad("DUPLICATE_ORIGINAL","该文件已归档为"+archived.getFirst().get("who")+"的合同，不能重复导入；如需更新请发起合同修订并上传新的签署件");
        var draft=db.rows("""
            SELECT CASE WHEN u.name IS NULL OR u.name='' THEN '该员工' ELSE '员工“'||u.name||'”' END AS who
            FROM employee_contract_drafts d
            JOIN attachments f ON f.company_id=d.company_id AND f.id IN (d.docx_attachment_id,d.pdf_attachment_id,d.signed_attachment_id)
            LEFT JOIN users u ON u.company_id=d.company_id AND u.id=d.employee_id
            WHERE d.company_id=? AND f.file_hash=? LIMIT 1
            """,company,hash);
        if(!draft.isEmpty())
            throw ApiError.bad("DUPLICATE_ORIGINAL","该文件是"+draft.getFirst().get("who")+"的待签合同稿，请上传双方签署后的正式合同");
    }

    public boolean isContractAttachment(String id) {
        return db.count("SELECT count(*) FROM hr_reserved_attachments WHERE attachment_id=?",id)>0;
    }

    public void requireCompanyAttachment(String company, String id) {
        db.one("""
            SELECT id FROM employee_contracts WHERE company_id=? AND attachment_id=?
            UNION ALL
            SELECT c.id FROM employee_contract_versions v JOIN employee_contracts c ON c.id=v.contract_id
            WHERE c.company_id=? AND v.original_id=?
            UNION ALL
            SELECT employee_id FROM employee_contract_drafts
            WHERE company_id=? AND (docx_attachment_id=? OR pdf_attachment_id=? OR signed_attachment_id=?)
            LIMIT 1
            """, company, id, company, id, company, id, id, id);
    }

    public Map<String,Object> signedPreview(Actor actor,String employee,String original){
        return db.one("""
            SELECT f.* FROM signed_original_previews v JOIN attachments f ON (f.company_id,f.id)=(v.company_id,v.pdf_id)
            WHERE v.company_id=? AND v.employee_id=? AND v.original_id=? AND f.owner_id=? AND f.contract_intake
              AND f.content_type='application/pdf' AND f.storage_state='READY' AND f.expires_at IS NULL FOR SHARE OF f
            """,actor.company(),employee,original,actor.id());
    }
    public Map<String,Object> intakePdf(Actor actor,String item,String original){
        return db.one("""
            SELECT f.* FROM hr_contract_intake_items i JOIN attachments f ON (f.company_id,f.id)=(i.company_id,i.pdf_id)
            WHERE i.company_id=? AND i.id=? AND i.attachment_id=? AND f.owner_id=? AND f.contract_intake
              AND f.content_type='application/pdf' AND f.storage_state='READY' FOR SHARE OF f
            """,actor.company(),item,original,actor.id());
    }
    public void requireIntake(Actor actor,String item,String attachment) {
        db.one("""
            SELECT i.id FROM hr_contract_intake_items i JOIN hr_contract_intake_batches b ON b.id=i.batch_id
            WHERE b.company_id=? AND b.actor_id=? AND b.status='REVIEW_READY' AND b.expires_at>now()
              AND i.id=? AND i.attachment_id=? AND i.status='VALID' FOR UPDATE
            """,actor.company(),actor.id(),item,attachment);
    }

    public List<Map<String, Object>> reminders(Actor actor) {
        return db.rows("""
            SELECT n.id,n.object_id,c.title,c.ends_on,c.version,u.name AS employee_name,n.created_at,
              (n.body->>'days')::int AS days,
              greatest(0,(c.ends_on-(now() AT TIME ZONE 'Asia/Shanghai')::date)) AS "remainingDays",
              CASE WHEN c.ends_on<(now() AT TIME ZONE 'Asia/Shanghai')::date THEN 'EXPIRED'
                   WHEN (c.ends_on-(now() AT TIME ZONE 'Asia/Shanghai')::date)<=30 THEN 'URGENT' ELSE 'SOON' END AS level
            FROM notifications n
            JOIN employee_contracts c ON c.company_id=n.company_id AND c.id=n.object_id
            JOIN users u ON u.company_id=c.company_id AND u.id=c.employee_id
            WHERE n.company_id=? AND n.recipient_id=? AND n.type='CONTRACT_EXPIRY' AND c.status='SIGNED' AND n.body->>'version'=c.version::text
              AND n.body->>'days' IN ('60','30')
            ORDER BY n.sequence DESC LIMIT 100
            """, actor.company(), actor.id());
    }

    public List<Map<String, Object>> lockExpiring(LocalDate day, String company) {
        return db.rows("""
            SELECT id,company_id,version FROM employee_contracts
            WHERE ends_on=? AND status='SIGNED' AND (?::text IS NULL OR company_id=?) FOR UPDATE SKIP LOCKED
            """, day, company, company);
    }

    public int queueReminder(String company, String user, String contract, int version, int days, String key) {
        return db.update("""
            INSERT INTO outbox_events(id,company_id,recipient_id,type,object_id,body,dedup_key)
            VALUES (?,?,?,'CONTRACT_EXPIRY',?,jsonb_build_object('version',?::int,'days',?::int,
                'level',CASE WHEN ?<=30 THEN 'URGENT' ELSE 'SOON' END),?) ON CONFLICT(dedup_key) DO NOTHING
            """, Db.id(), company, user, contract, version, days, days, key);
    }

    public void audit(Actor actor, String type, String id, Map<String, Object> metadata, String reason) {
        db.audit(actor, type, id, Map.of(), metadata, reason);
    }
}
