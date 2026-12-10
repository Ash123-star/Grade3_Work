package cn.workpanel.module.organization.infrastructure;

import cn.workpanel.core.Actor;
import cn.workpanel.core.Db;
import org.springframework.stereotype.Repository;
import java.util.Map;

@Repository
public class ContractDraftRepository {
    private final Db db;
    public ContractDraftRepository(Db db) { this.db = db; }

    public Map<String,Object> get(String company, String employee, boolean lock) {
        return db.one("""
            SELECT employee_id, version, template_version, fields, status,term_type,starts_on,ends_on,signed_on,archive_id
            FROM employee_contract_drafts WHERE company_id=? AND employee_id=?
            """ + (lock ? " FOR UPDATE" : ""), company, employee);
    }

    public void update(Actor actor, String employee, int version, Map<String,String> patch) {
        Db.conflict(db.update("""
            WITH saved AS (
                UPDATE employee_contract_drafts SET fields=fields || ?::jsonb, version=version+1
                WHERE company_id=? AND employee_id=? AND version=?
                RETURNING company_id,employee_id,version,fields,template_version,status,term_type,starts_on,ends_on,signed_on,archive_id
            )
            INSERT INTO employee_contract_draft_versions(company_id,employee_id,version,fields,template_version,status,term_type,starts_on,ends_on,signed_on,archive_id,changed_by)
            SELECT company_id,employee_id,version,fields,template_version,status,term_type,starts_on,ends_on,signed_on,archive_id,? FROM saved
            """, db.write(patch), actor.company(), employee, version, actor.id()));
    }

    public Map<String,Object> snapshot(String company,String employee,int version) {
        return db.one("SELECT employee_id,version,template_version,fields,status,term_type,starts_on,ends_on,signed_on,archive_id FROM employee_contract_draft_versions WHERE company_id=? AND employee_id=? AND version=?",company,employee,version);
    }

    public void transition(Actor actor,String employee,int version,String status,String type,java.time.LocalDate start,
                           java.time.LocalDate end,java.time.LocalDate signed,String archive) {
        Db.conflict(db.update("""
            WITH saved AS (
              UPDATE employee_contract_drafts SET version=version+1,status=?,term_type=?,starts_on=?,ends_on=?,signed_on=?,archive_id=?
              WHERE company_id=? AND employee_id=? AND version=?
              RETURNING company_id,employee_id,version,fields,template_version,status,term_type,starts_on,ends_on,signed_on,archive_id)
            INSERT INTO employee_contract_draft_versions(company_id,employee_id,version,fields,template_version,status,term_type,starts_on,ends_on,signed_on,archive_id,changed_by)
            SELECT company_id,employee_id,version,fields,template_version,status,term_type,starts_on,ends_on,signed_on,archive_id,? FROM saved
            """,status,type,start,end,signed,archive,actor.company(),employee,version,actor.id()));
    }
}
