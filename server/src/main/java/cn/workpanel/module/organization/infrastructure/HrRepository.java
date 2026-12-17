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

    public List<Map<String, Object>> people(Actor actor, int cursor, int limit) {
        return db.rows("""
            SELECT u.id,u.name,u.department_id,dep.name department_name,u.team_id,tm.name team_name,u.business_position,u.status,
              u.id=? AS is_admin,COALESCE(d.duties,'') duties,COALESCE(d.version,0) duties_version,
              draft.version AS contract_draft_version,draft.status AS contract_draft_status,
              draft.title AS contract_draft_title,draft.starts_on AS contract_draft_starts_on,
              draft.ends_on AS contract_draft_ends_on,draft.contract_id AS contract_draft_contract_id,
              CASE WHEN u.id=? THEN 'MANAGE' ELSE 'NONE' END access,0 AS grant_version
            FROM users u
            LEFT JOIN departments dep ON dep.id=u.department_id AND dep.company_id=u.company_id
            LEFT JOIN teams tm ON tm.id=u.team_id AND tm.company_id=u.company_id
            LEFT JOIN employee_duties d ON d.company_id=u.company_id AND d.employee_id=u.id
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

    public Map<String, Object> contract(Actor actor, String id, boolean lock) {
        return db.one("SELECT * FROM employee_contracts WHERE company_id=? AND id=?" + (lock ? " FOR UPDATE" : ""),
            actor.company(), id);
    }

    public Map<String,Object> contracts(Actor actor,String employee,String search,String filter,int cursor,int limit,LocalDate today){
        String condition=switch(filter){
            case "ACTIVE" -> " AND c.status='SIGNED' AND d.day BETWEEN c.starts_on AND c.ends_on";
            case "EXPIRING" -> " AND c.status='SIGNED' AND c.ends_on BETWEEN d.day AND d.day+30";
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
        var items=db.rows("SELECT c.*,u.name employee_name"+from+" ORDER BY c.created_at DESC,c.id LIMIT ? OFFSET ?",
            today,actor.company(),employee,employee,search,search,limit,cursor);
        return Map.of("items",items,"total",db.count("SELECT count(*)"+from,today,actor.company(),employee,employee,search,search));
    }

    public void createSignedContract(Actor actor, String id, String employee, String title, LocalDate start,
                                     LocalDate end, String attachment, LocalDate signedOn) {
        db.update("""
            INSERT INTO employee_contracts(id,company_id,employee_id,title,starts_on,ends_on,attachment_id,created_by,status,signed_on,proof_type)
            SELECT ?,?,?,?,?,?,?,?,'SIGNED',?,CASE WHEN role='FOUNDER' THEN 'FOUNDER_APPOINTMENT' ELSE 'EMPLOYMENT_CONTRACT' END
            FROM users WHERE company_id=? AND id=?
            """, id, actor.company(), employee, title, start, end, attachment, actor.id(), signedOn,actor.company(),employee);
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
                              LocalDate end, int version, String attachment, LocalDate signedOn) {
        return db.update("""
            UPDATE employee_contracts SET title=?,starts_on=?,ends_on=?,attachment_id=?,signed_on=?,version=version+1
            WHERE company_id=? AND id=? AND employee_id=? AND version=? AND status='SIGNED'
            """,title,start,end,attachment,signedOn,actor.company(),id,employee,version);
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
        if(hash.equals("b5de5d4940fed33a1d3816ced0a40a5452e5e436830fbc34b0a817a23e280c58") ||
            db.count("SELECT count(*) FROM unsigned_contract_hashes WHERE company_id=? AND file_hash=?",actor.company(),hash)>0 ||
            db.count("""
            SELECT count(*) FROM attachments f
            WHERE f.company_id=? AND f.file_hash=? AND (
                EXISTS(SELECT 1 FROM employee_contract_versions v WHERE v.original_id=f.id OR v.pdf_id=f.id)
                OR EXISTS(SELECT 1 FROM employee_contracts c WHERE c.attachment_id=f.id)
                OR EXISTS(SELECT 1 FROM employee_contract_drafts d WHERE f.id IN (d.docx_attachment_id,d.pdf_attachment_id,d.signed_attachment_id)))
            """,actor.company(),hash)>0)
            throw ApiError.bad("DUPLICATE_ORIGINAL","不能重复使用已归档文件或待签稿，请上传新签署件");
        return file;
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
            SELECT n.id,n.object_id,c.title,c.ends_on,n.created_at FROM notifications n
            JOIN employee_contracts c ON c.company_id=n.company_id AND c.id=n.object_id
            WHERE n.company_id=? AND n.recipient_id=? AND n.type='CONTRACT_EXPIRY' AND c.status='SIGNED' AND n.body->>'version'=c.version::text
            ORDER BY n.sequence DESC LIMIT 100
            """, actor.company(), actor.id());
    }

    public List<Map<String, Object>> lockExpiring(LocalDate day, String company) {
        return db.rows("""
            SELECT id,company_id,version FROM employee_contracts
            WHERE ends_on=? AND status='SIGNED' AND (?::text IS NULL OR company_id=?) FOR UPDATE SKIP LOCKED
            """, day, company, company);
    }

    public int queueReminder(String company, String user, String contract, int version, String key) {
        return db.update("""
            INSERT INTO outbox_events(id,company_id,recipient_id,type,object_id,body,dedup_key)
            VALUES (?,?,?,'CONTRACT_EXPIRY',?,jsonb_build_object('version',?::int),?) ON CONFLICT(dedup_key) DO NOTHING
            """, Db.id(), company, user, contract, version, key);
    }

    public void audit(Actor actor, String type, String id, Map<String, Object> metadata, String reason) {
        db.audit(actor, type, id, Map.of(), metadata, reason);
    }
}
