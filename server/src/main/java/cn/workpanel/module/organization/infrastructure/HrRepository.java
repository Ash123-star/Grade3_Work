package cn.workpanel.module.organization.infrastructure;

import cn.workpanel.core.Actor;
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

    public List<Map<String, Object>> contracts(Actor actor, String employee, int cursor, int limit) {
        return db.rows("""
            SELECT c.*,u.name employee_name FROM employee_contracts c
            JOIN users u ON u.id=c.employee_id AND u.company_id=c.company_id
            WHERE c.company_id=? AND (?='' OR c.employee_id=?) ORDER BY c.created_at DESC,c.id LIMIT ? OFFSET ?
            """, actor.company(), employee, employee, limit, cursor);
    }

    public long contractCount(String company, String employee) {
        return db.count("SELECT count(*) FROM employee_contracts WHERE company_id=? AND (?='' OR employee_id=?)", company, employee, employee);
    }

    public void createContract(Actor actor, String id, String employee, String title, LocalDate start,
                               LocalDate end, String attachment) {
        db.update("""
            INSERT INTO employee_contracts(id,company_id,employee_id,title,starts_on,ends_on,attachment_id,created_by,status)
            VALUES (?,?,?,?,?,?,?,?,'SIGNED')
            """, id, actor.company(), employee, title, start, end, attachment, actor.id());
    }

    public void createSignedContract(Actor actor, String id, String employee, String title, LocalDate start,
                                     LocalDate end, String attachment, LocalDate signedOn) {
        db.update("""
            INSERT INTO employee_contracts(id,company_id,employee_id,title,starts_on,ends_on,attachment_id,created_by,status,signed_on)
            VALUES (?,?,?,?,?,?,?,?,'SIGNED',?)
            """, id, actor.company(), employee, title, start, end, attachment, actor.id(), signedOn);
    }

    public int terminateContract(Actor actor, String id, String reason, LocalDate effectiveOn) {
        return db.update("""
            UPDATE employee_contracts SET status='TERMINATED',terminated_at=now(),termination_reason=?,termination_effective_on=?,version=version+1
            WHERE company_id=? AND id=? AND status='SIGNED'
            """, reason, effectiveOn, actor.company(), id);
    }

    public int updateContract(Actor actor, String id, String employee, String title, LocalDate start,
                              LocalDate end, int version) {
        return db.update("""
            UPDATE employee_contracts SET employee_id=?,title=?,starts_on=?,ends_on=?,version=version+1
            WHERE company_id=? AND id=? AND version=?
            """, employee, title, start, end, actor.company(), id, version);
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
            SELECT version,snapshot,changed_by,changed_at FROM employee_contract_versions
            WHERE contract_id=? ORDER BY version DESC
            """, contract);
    }

    public void saveVersion(Actor actor, String id, int version, Map<String, Object> snapshot) {
        db.update("INSERT INTO employee_contract_versions(contract_id,version,snapshot,changed_by) VALUES (?,?,?::jsonb,?)",
            id, version, db.write(snapshot), actor.id());
    }

    public void lockEligibleAttachment(Actor actor, String attachment) {
        db.one("""
            SELECT id FROM attachments WHERE id=? AND company_id=? AND owner_id=? AND storage_state='READY'
              AND task_id IS NULL AND expires_at IS NULL FOR UPDATE
            """, attachment, actor.company(), actor.id());
    }

    public boolean isContractAttachment(String id) {
        return db.count("SELECT count(*) FROM hr_reserved_attachments WHERE attachment_id=?",id)>0;
    }

    public void requireCompanyAttachment(String company, String id) {
        db.one("""
            SELECT id FROM employee_contracts WHERE company_id=? AND attachment_id=?
            UNION ALL
            SELECT employee_id FROM employee_contract_drafts
            WHERE company_id=? AND (docx_attachment_id=? OR pdf_attachment_id=? OR signed_attachment_id=?)
            LIMIT 1
            """, company, id, company, id, id, id);
    }

    public void requireIntake(Actor actor,String item,String attachment) {
        db.one("""
            SELECT i.id FROM hr_contract_intake_items i JOIN hr_contract_intake_batches b ON b.id=i.batch_id
            WHERE b.company_id=? AND b.actor_id=? AND b.status='REVIEW_READY' AND b.expires_at>now()
              AND i.id=? AND i.attachment_id=? AND i.status='VALID' FOR UPDATE
            """,actor.company(),actor.id(),item,attachment);
    }

    public boolean attachmentInUse(String id) {
        return isContractAttachment(id)
            || db.count("SELECT count(*) FROM (SELECT attachment_id FROM customer_progress_attachments UNION ALL SELECT attachment_id FROM customer_participation_attachments) customer_files WHERE attachment_id=?", id) > 0
            || db.count("SELECT count(*) FROM attachment_bindings WHERE attachment_id=?", id) > 0
            || db.count("SELECT count(*) FROM users WHERE profile->>'avatarAttachmentId'=?", id) > 0
            || db.count("SELECT count(*) FROM generated_files WHERE attachment_id=?", id) > 0;
    }

    public List<Map<String, Object>> reminders(Actor actor) {
        return db.rows("""
            SELECT n.id,n.object_id,c.title,c.ends_on,n.created_at FROM notifications n
            JOIN employee_contracts c ON c.company_id=n.company_id AND c.id=n.object_id
            WHERE n.company_id=? AND n.recipient_id=? AND n.type='CONTRACT_EXPIRY' AND c.status='SIGNED'
            ORDER BY n.sequence DESC LIMIT 100
            """, actor.company(), actor.id());
    }

    public List<Map<String, Object>> lockExpiring(LocalDate day, String company) {
        return db.rows("""
            SELECT id,company_id,version FROM employee_contracts
            WHERE ends_on=? AND status='SIGNED' AND (?::text IS NULL OR company_id=?) FOR UPDATE SKIP LOCKED
            """, day, company, company);
    }

    public int queueReminder(String company, String user, String contract, String key) {
        return db.update("""
            INSERT INTO outbox_events(id,company_id,recipient_id,type,object_id,body,dedup_key)
            VALUES (?,?,?,'CONTRACT_EXPIRY',?,'{}',?) ON CONFLICT(dedup_key) DO NOTHING
            """, Db.id(), company, user, contract, key);
    }

    public void audit(Actor actor, String type, String id, Map<String, Object> metadata, String reason) {
        db.audit(actor, type, id, Map.of(), metadata, reason);
    }
}
