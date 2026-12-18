package cn.workpanel.module.organization.infrastructure;

import cn.workpanel.core.Actor;
import cn.workpanel.core.Db;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.Map;

@Repository
public class ContractDraftRepository {
    private final Db db;
    public ContractDraftRepository(Db db) { this.db = db; }

    public void rememberUnsigned(Actor actor,String version,String... hashes){
        for(String hash:hashes) db.update("""
            INSERT INTO unsigned_contract_hashes(company_id,file_hash,template_version) VALUES (?,?,?)
            ON CONFLICT DO NOTHING
            """,actor.company(),hash,version);
    }

    public java.util.Optional<Map<String,Object>> activeTemplate(String company) {
        var rows = db.rows("""
            SELECT t.id,t.template_version,t.source_note,t.attachment_id,t.created_at,
                   f.filename,f.content_type,f.file_hash,f.storage_provider,f.object_key,f.size_bytes,f.data
            FROM company_contract_templates t
            JOIN attachments f ON f.company_id=t.company_id AND f.id=t.attachment_id
            WHERE t.company_id=? AND t.active AND f.storage_state='READY'
            ORDER BY t.created_at DESC LIMIT 1
            """, company);
        return rows.isEmpty() ? java.util.Optional.empty() : java.util.Optional.of(rows.getFirst());
    }

    public Map<String,Object> saveCompanyTemplate(Actor actor, String attachmentId, String templateVersion, String sourceNote) {
        String id = Db.id();
        db.update("UPDATE company_contract_templates SET active=false WHERE company_id=? AND active", actor.company());
        db.update("""
            INSERT INTO company_contract_templates(id,company_id,attachment_id,template_version,source_note,active,created_by)
            VALUES (?,?,?,?,?,true,?)
            """, id, actor.company(), attachmentId, templateVersion, sourceNote, actor.id());
        return Map.of("id", id, "attachmentId", attachmentId, "templateVersion", templateVersion, "sourceNote", sourceNote);
    }
    public Map<String,Object> get(String company, String employee, boolean lock) {
        return db.one("""
            SELECT d.employee_id,d.version,d.template_version,d.fields,d.status,d.title,d.starts_on,d.ends_on,
                   d.contract_id,d.generated_version,d.docx_attachment_id,d.pdf_attachment_id,d.signed_attachment_id,
                   d.submitted_at,d.signed_at,d.terminated_at,d.termination_reason,d.termination_effective_on,
                   d.generation_attempts,d.last_generation_error,u.name AS employee_name
            FROM employee_contract_drafts d
            JOIN users u ON u.company_id=d.company_id AND u.id=d.employee_id
            WHERE d.company_id=? AND d.employee_id=?
            """ + (lock ? " FOR UPDATE OF d" : ""), company, employee);
    }

    /** Saves provided field sections and optional archive metadata under one version check. */
    public void update(Actor actor, String employee, int version, Map<String,String> patch,
                       String title, LocalDate startsOn, LocalDate endsOn) {
        Db.conflict(db.update("""
            WITH saved AS (
                UPDATE employee_contract_drafts d SET
                    fields=d.fields || ?::jsonb,
                    title=COALESCE(?,d.title),
                    starts_on=COALESCE(?,d.starts_on),
                    ends_on=COALESCE(?,d.ends_on),
                    version=d.version+1
                WHERE d.company_id=? AND d.employee_id=? AND d.version=? AND d.status='DRAFT'
                RETURNING d.company_id,d.employee_id,d.version,d.fields,d.template_version,d.title,d.starts_on,d.ends_on,d.status
            )
            INSERT INTO employee_contract_draft_versions(company_id,employee_id,version,fields,template_version,title,starts_on,ends_on,status,changed_by)
            SELECT company_id,employee_id,version,fields,template_version,title,starts_on,ends_on,status,? FROM saved
            """, db.write(patch), title, startsOn, endsOn, actor.company(), employee, version, actor.id()));
    }

    public void submit(Actor actor, String employee, int version, int generatedVersion,
                       String docxAttachment, String pdfAttachment, LocalDate startsOn, LocalDate endsOn) {
        Db.conflict(db.update("""
            WITH saved AS (
                UPDATE employee_contract_drafts d SET
                    status='PENDING_SIGNATURE',template_version='general-pds-2020-b5de5d49',generated_version=?,docx_attachment_id=?,pdf_attachment_id=?,
                    submitted_at=now(),submitted_by=?,version=d.version+1
                WHERE d.company_id=? AND d.employee_id=? AND d.version=? AND d.status='DRAFT'
                  AND d.title IS NOT NULL AND d.starts_on IS NOT NULL AND d.ends_on IS NOT NULL
                RETURNING d.company_id,d.employee_id,d.version,d.fields,d.template_version,d.title,d.starts_on,d.ends_on,d.status
            )
            INSERT INTO employee_contract_draft_versions(company_id,employee_id,version,fields,template_version,title,starts_on,ends_on,status,changed_by)
            SELECT company_id,employee_id,version,fields,template_version,title,starts_on,ends_on,status,? FROM saved
            """, generatedVersion, docxAttachment, pdfAttachment, actor.id(), actor.company(), employee, version, actor.id()));
        if (startsOn.isAfter(endsOn)) throw cn.workpanel.core.ApiError.bad("INVALID_CONTRACT_DATE", "到期日不能早于开始日");
    }

    public int sign(Actor actor, String employee, int version, String contractId, String signedAttachment,
                    LocalDate signedOn) {
        return db.update("""
            UPDATE employee_contract_drafts SET status='SIGNED',contract_id=?,
                signed_attachment_id=COALESCE(?,signed_attachment_id),signed_at=now(),signed_by=?,
                version=version+1
            WHERE company_id=? AND employee_id=? AND version=? AND status='PENDING_SIGNATURE'
              AND generated_version IS NOT NULL
            """, contractId, signedAttachment, actor.id(), actor.company(), employee, version);
    }

    public int terminate(Actor actor, String employee, int version, String reason, LocalDate effectiveOn) {
        return db.update("""
            UPDATE employee_contract_drafts SET status='TERMINATED',terminated_at=now(),terminated_by=?,
                termination_reason=?,termination_effective_on=?,version=version+1
            WHERE company_id=? AND employee_id=? AND version=? AND status='SIGNED'
            """, actor.id(), reason, effectiveOn, actor.company(), employee, version);
    }

    public void failed(String company, String employee, int version, String error) {
        db.update("""
            UPDATE employee_contract_drafts SET generation_attempts=generation_attempts+1,last_generation_error=?
            WHERE company_id=? AND employee_id=? AND version=? AND status='DRAFT'
            """, error == null ? "" : error.substring(0, Math.min(error.length(), 500)), company, employee, version);
    }
}
