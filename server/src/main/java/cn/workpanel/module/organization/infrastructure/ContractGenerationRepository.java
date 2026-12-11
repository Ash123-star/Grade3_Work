package cn.workpanel.module.organization.infrastructure;

import cn.workpanel.core.*;
import org.springframework.stereotype.Repository;
import java.util.*;

@Repository
public class ContractGenerationRepository {
    private final Db db;
    public ContractGenerationRepository(Db db){this.db=db;}
    public Map<String,Object> get(String company,String employee,int version){
        var rows=db.rows("SELECT version,state,error_code AS \"errorCode\",docx_id AS \"docxId\",pdf_id AS \"pdfId\" FROM employee_contract_generations WHERE company_id=? AND employee_id=? AND version=?",company,employee,version);
        return rows.isEmpty()?Map.of("version",version,"state","NOT_REQUESTED"):rows.getFirst();
    }
    public void enqueue(Actor actor,String employee,int version){
        db.update("""
            INSERT INTO employee_contract_generations(company_id,employee_id,version,requested_by) VALUES (?,?,?,?)
            ON CONFLICT(company_id,employee_id,version) DO UPDATE SET state='QUEUED',requested_by=excluded.requested_by,error_code=NULL,updated_at=now()
            WHERE employee_contract_generations.state='FAILED'
            """,actor.company(),employee,version,actor.id());
    }
    public Map<String,Object> claim(String lease){
        var rows=db.rows("""
            WITH pick AS (SELECT company_id,employee_id,version FROM employee_contract_generations
              WHERE state='QUEUED' OR state='RUNNING' AND updated_at<now()-interval '15 minutes'
              ORDER BY updated_at,company_id,employee_id,version FOR UPDATE SKIP LOCKED LIMIT 1)
            UPDATE employee_contract_generations g SET state='RUNNING',lease=?,updated_at=now()
            FROM pick p WHERE (g.company_id,g.employee_id,g.version)=(p.company_id,p.employee_id,p.version) RETURNING g.*
            """,lease);
        return rows.isEmpty()?Map.of():rows.getFirst();
    }
    public Actor requester(Map<String,Object> job){return Actor.from(db.one("SELECT * FROM users WHERE company_id=? AND id=?",job.get("company_id"),job.get("requested_by")));}
    public void finish(Map<String,Object> job,String docx,String pdf){
        for(String id:new TreeSet<>(List.of(docx,pdf)))
            db.one("""
                SELECT id FROM attachments f WHERE company_id=? AND id=? AND storage_state='READY' AND expires_at IS NULL AND task_id IS NULL
                AND NOT EXISTS(SELECT 1 FROM attachment_bindings b WHERE b.company_id=f.company_id AND b.attachment_id=f.id)
                AND NOT EXISTS(SELECT 1 FROM customer_progress_attachments b WHERE b.company_id=f.company_id AND b.attachment_id=f.id)
                AND NOT EXISTS(SELECT 1 FROM customer_participation_attachments b WHERE b.company_id=f.company_id AND b.attachment_id=f.id)
                AND NOT EXISTS(SELECT 1 FROM employee_contracts b WHERE b.company_id=f.company_id AND b.attachment_id=f.id)
                AND NOT EXISTS(SELECT 1 FROM generated_files b WHERE b.company_id=f.company_id AND b.attachment_id=f.id)
                AND NOT EXISTS(SELECT 1 FROM users u WHERE u.company_id=f.company_id AND u.profile->>'avatarAttachmentId'=f.id)
                FOR UPDATE
                """,job.get("company_id"),id);
        Db.conflict(db.update("""
            UPDATE employee_contract_generations SET state='READY',docx_id=?,pdf_id=?,error_code=NULL,updated_at=now()
            WHERE company_id=? AND employee_id=? AND version=? AND lease=? AND state='RUNNING'
            """,docx,pdf,job.get("company_id"),job.get("employee_id"),job.get("version"),job.get("lease")));
    }
    public void fail(Map<String,Object> job){
        db.update("UPDATE employee_contract_generations SET state='FAILED',error_code='CONTRACT_GENERATION_FAILED',updated_at=now() WHERE company_id=? AND employee_id=? AND version=? AND lease=? AND state='RUNNING'",
            job.get("company_id"),job.get("employee_id"),job.get("version"),job.get("lease"));
    }
}
