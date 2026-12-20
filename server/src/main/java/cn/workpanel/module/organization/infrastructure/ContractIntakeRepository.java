package cn.workpanel.module.organization.infrastructure;

import cn.workpanel.core.*;
import cn.workpanel.module.organization.domain.*;
import java.util.*;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.*;

@Repository
public class ContractIntakeRepository {
    private final Db db;
    public ContractIntakeRepository(Db db){this.db=db;}
    public record Original(String id,String filename,String type,String hash){}
    @Transactional public String create(Actor a,List<Original> originals){
        String batch=Db.id();int seq=0;
        db.update("INSERT INTO hr_contract_intake_batches(id,company_id,actor_id,total_files) VALUES (?,?,?,?)",
            batch,a.company(),a.id(),originals.size());
        for(var f:originals)db.update("""
            INSERT INTO hr_contract_intake_items(id,batch_id,company_id,seq_no,attachment_id,filename,detected_type,file_hash)
            VALUES (?,?,?,?,?,?,?,?)
            """,Db.id(),batch,a.company(),++seq,f.id(),f.filename(),f.type(),f.hash());
        db.audit(a,"CONTRACT_INTAKE_STARTED",batch,null,Map.of("files",seq),"合同预检");
        return batch;
    }
    public List<Map<String,Object>> unfinished(Actor a){
        return db.rows("""
            SELECT b.id AS "batchId",b.status,b.total_files AS "totalFiles",b.processed_files AS "processedFiles",
                b.valid_count AS "validCount",b.created_at AS "createdAt",i.filename AS "firstFilename"
            FROM hr_contract_intake_batches b JOIN hr_contract_intake_items i
                ON i.company_id=b.company_id AND i.batch_id=b.id AND i.seq_no=1
            WHERE b.company_id=? AND b.actor_id=? AND b.expires_at>now()
                AND b.status IN ('QUEUED','PARSING','REVIEW_READY','EMPTY')
            ORDER BY b.created_at DESC,b.id DESC LIMIT 20
            """,a.company(),a.id());
    }
    public Map<String,Object> batch(Actor a,String batch,boolean lock){
        return db.one("""
            SELECT id AS "batchId",status,total_files AS "totalFiles",processed_files AS "processedFiles",
                valid_count AS "validCount",ignored_count AS "ignoredCount",failed_count AS "failedCount"
            FROM hr_contract_intake_batches WHERE id=? AND company_id=? AND actor_id=? AND expires_at>now()
            """+(lock?" FOR UPDATE":""),batch,a.company(),a.id());
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Map<String,Object> report(Actor a,String batch,boolean full){
        var result=batch(a,batch,false);
        var files=db.rows("""
            SELECT id AS "itemId",seq_no AS "seqNo",filename,status,version FROM hr_contract_intake_items
            WHERE batch_id=? AND company_id=? ORDER BY seq_no
            """,batch,a.company());
        result.put("files",files);
        if(full){
            var rows=db.rows("""
                SELECT id AS "itemId",seq_no AS "seqNo",filename,status,version,reject_reason AS "rejectReason",
                  ocr_excerpt AS "ocrExcerpt",extracted_fields AS fields,evidences,warnings,match_action AS "matchAction",
                  matched_employee_id AS "matchedEmployeeId",avg_confidence AS "avgConfidence"
                FROM hr_contract_intake_items WHERE batch_id=? AND company_id=? ORDER BY seq_no
                """,batch,a.company());
            for(String state:List.of("VALID","IGNORED","FAILED"))
                result.put(state.toLowerCase(Locale.ROOT)+"Items",rows.stream().filter(r->state.equals(r.get("status"))).toList());
        }
        return result;
    }
    public record Job(Actor actor,String batch,String item,int version,String type,Map<String,Object> file){}
    // Durable queue: a crashed worker's lease can be reclaimed; stale completions cannot overwrite it.
    @Transactional public Optional<Job> claim(){
        var rows=db.rows("""
            SELECT i.id,i.batch_id,i.company_id,i.attachment_id,i.detected_type,i.version,b.actor_id
            FROM hr_contract_intake_items i JOIN hr_contract_intake_batches b ON b.id=i.batch_id
            WHERE b.expires_at>now() AND b.status IN ('QUEUED','PARSING') AND
              (i.status='QUEUED' OR i.status='PARSING' AND i.updated_at<now()-interval '5 minutes')
            ORDER BY b.created_at,i.seq_no LIMIT 1 FOR UPDATE OF i SKIP LOCKED
            """);
        if(rows.isEmpty())return Optional.empty();
        var row=rows.getFirst();String batch=Db.str(row,"batch_id"),item=Db.str(row,"id");
        var a=Actor.from(db.one("SELECT * FROM users WHERE company_id=? AND id=?",row.get("company_id"),row.get("actor_id")));
        var file=db.one("SELECT * FROM attachments WHERE company_id=? AND owner_id=? AND id=? AND contract_intake AND storage_state='READY'",
            a.company(),a.id(),row.get("attachment_id"));
        db.update("UPDATE hr_contract_intake_items SET status='PARSING',version=version+1,updated_at=now() WHERE id=?",item);
        db.update("UPDATE hr_contract_intake_batches SET status='PARSING',updated_at=now() WHERE id=?",batch);
        return Optional.of(new Job(a,batch,item,(int)row.get("version")+1,Db.str(row,"detected_type"),file));
    }
    private String organization(String company,String name,String department){
        if(name.isBlank())return "";
        var args=new ArrayList<Object>(List.of(company));
        String from="departments WHERE company_id=?";
        if(department!=null){
            from="teams WHERE company_id=? AND department_id=?";
            args.add(department);
        }
        args.addAll(List.of(name,name,name));
        var matches=db.rows("SELECT id,name FROM "+from+
            " AND (strpos(name,?)>0 OR strpos(?,name)>0) ORDER BY (name=?) DESC LIMIT 2",args.toArray());
        if(matches.size()==1||matches.size()==2&&name.equals(matches.getFirst().get("name"))&&!name.equals(matches.getLast().get("name")))
            return Db.str(matches.getFirst(),"id");
        return "";
    }
    private String suggest(Job job,ContractEvidence evidence){
        var f=evidence.fields();String c=job.actor().company();
        var department=organization(c,Db.str(f,"department"),null);
        var team=department.isEmpty()?"":organization(c,Db.str(f,"team"),department);
        f.put("departmentId",department);f.put("teamId",team);
        if(team.isEmpty())evidence.warnings().add("请核对部门和组");
        var card=Db.str(f,"idCardNumber");
        String phone=Db.str(f,"phone"),name=Db.str(f,"name");
        var hits=db.rows("""
            SELECT u.id,u.name,u.account,u.version,coalesce(d.version,0) AS dv,
              CASE WHEN u.id_card_number=nullif(?,'') THEN 1 WHEN u.phone=nullif(?,'') THEN 2 ELSE 3 END AS priority
            FROM users u LEFT JOIN employee_duties d ON d.company_id=u.company_id AND d.employee_id=u.id
            WHERE u.company_id=? AND (u.id_card_number=nullif(?,'') OR u.phone=nullif(?,'') OR u.name=nullif(?,''))
            ORDER BY priority,u.id LIMIT 2
            """,card,phone,c,card,phone,name);
        if(!hits.isEmpty()&&!Integer.valueOf(3).equals(hits.getFirst().get("priority"))){
            var user=hits.getFirst();
            f.put("matchedName",user.get("name"));f.put("matchedAccount",user.get("account"));
            f.put("employeeVersion",user.get("version"));f.put("dutiesVersion",user.get("dv"));
            f.put("matchField",Integer.valueOf(1).equals(user.get("priority"))?"idCardNumber":"phone");
            if(hits.size()>1&&!user.get("priority").equals(hits.getLast().get("priority")))
                evidence.warnings().add("身份证号与手机号分别匹配到不同员工，请人工核对归属");
            else if(!name.equals(user.get("name")))
                evidence.warnings().add("合同姓名与匹配员工的姓名不同，请核对已有员工身份");
            return Db.str(user,"id");
        }
        if(!hits.isEmpty()){
            f.put("sameNameOnly",true);
            evidence.warnings().add("存在同名员工，请核实身份；确认不是同一人后再新建员工");
        }
        f.put("account","emp_"+job.item().substring(0,8));
        return null;
    }
    @Transactional public void finish(Job job,String status,String reason,String excerpt,Double score,ContractEvidence evidence){
        var a=job.actor();batch(a,job.batch(),true);
        String employee=evidence==null?null:suggest(job,evidence);
        String action=evidence==null?null:employee==null?"CREATE_NEW":"ATTACH_EXISTING";
        int changed=db.update("""
            UPDATE hr_contract_intake_items SET status=?,reject_reason=?,ocr_excerpt=?,avg_confidence=?,
              extracted_fields=?::jsonb,evidences=?::jsonb,warnings=?::jsonb,document_category=?,
              match_action=?,matched_employee_id=?,selected=?,updated_at=now(),version=version+1
            WHERE company_id=? AND batch_id=? AND id=? AND status='PARSING' AND version=?
            """,status,reason,excerpt,score,evidence==null?"{}":db.write(evidence.fields()),
            evidence==null?"{}":db.write(evidence.quotes()),evidence==null?"[]":db.write(evidence.warnings()),
            evidence==null?null:"EMPLOYMENT_CONTRACT",action,employee,false,a.company(),job.batch(),job.item(),job.version());
        if(changed==0)return;
        db.update("""
            UPDATE hr_contract_intake_batches SET processed_files=processed_files+1,
              valid_count=valid_count+?,ignored_count=ignored_count+?,failed_count=failed_count+?,
              status=CASE WHEN processed_files+1<total_files THEN 'PARSING'
                WHEN valid_count+?>0 THEN 'REVIEW_READY' ELSE 'EMPTY' END,updated_at=now()
            WHERE company_id=? AND id=?
            """,evidence==null?0:1,status.equals("IGNORED")?1:0,status.equals("FAILED")?1:0,
            evidence==null?0:1,a.company(),job.batch());
    }
    public Map<String,Object> original(Actor actor,String batch,String item) {
        return db.one("""
            SELECT f.* FROM hr_contract_intake_items i
            JOIN hr_contract_intake_batches b ON (b.company_id,b.id)=(i.company_id,i.batch_id)
            JOIN attachments f ON (f.company_id,f.id)=(i.company_id,i.attachment_id)
            WHERE b.company_id=? AND b.actor_id=? AND b.id=? AND i.id=? AND b.expires_at>now()
              AND f.owner_id=b.actor_id AND f.contract_intake AND f.storage_state='READY'
            """,actor.company(),actor.id(),batch,item);
    }
    public Optional<Map<String,Object>> needsPdf(Actor actor,String batch,String item,int version){
        return db.rows("""
            SELECT f.* FROM hr_contract_intake_items i
            JOIN hr_contract_intake_batches b ON (b.company_id,b.id)=(i.company_id,i.batch_id)
            JOIN attachments f ON (f.company_id,f.id)=(i.company_id,i.attachment_id)
            WHERE b.company_id=? AND b.actor_id=? AND b.id=? AND i.id=? AND i.version=?
              AND b.expires_at>now() AND b.status IN ('REVIEW_READY','EMPTY')
              AND i.status IN ('VALID','FAILED','IGNORED') AND i.pdf_id IS NULL AND i.detected_type<>'PDF'
              AND f.owner_id=b.actor_id AND f.contract_intake AND f.storage_state='READY'
            """,actor.company(),actor.id(),batch,item,version).stream().findFirst();
    }
    public void stagePdf(Actor actor,String batch,String item,String original,String pdf){
        db.update("""
            UPDATE hr_contract_intake_items SET pdf_id=? WHERE company_id=? AND batch_id=? AND id=?
              AND attachment_id=? AND pdf_id IS NULL AND status IN ('VALID','FAILED','IGNORED')
            """,pdf,actor.company(),batch,item,original);
    }
    public void reviewManually(Actor actor,String batch,String item,int version,String reason){
        int changed=db.update("""
            UPDATE hr_contract_intake_items SET status='VALID',updated_at=now()
            WHERE company_id=? AND batch_id=? AND id=? AND version=? AND status IN ('FAILED','IGNORED')
            """,actor.company(),batch,item,version);
        if(changed==0&&db.count("""
            SELECT count(*) FROM hr_contract_intake_items
            WHERE company_id=? AND batch_id=? AND id=? AND version=? AND status='VALID'
            """,actor.company(),batch,item,version)==0)throw ApiError.conflict();
        db.update("UPDATE hr_contract_intake_batches SET status='REVIEW_READY' WHERE company_id=? AND id=? AND status='EMPTY'",actor.company(),batch);
        db.audit(actor,"CONTRACT_MANUAL_CHECK",item,null,Map.of("batchId",batch,"version",version),reason);
    }
    public void verifyRole(Actor actor,String employee,boolean founder){
        var row=db.one("SELECT role,status FROM users WHERE company_id=? AND id=? FOR SHARE",actor.company(),employee);
        if(!"ACTIVE".equals(row.get("status")))
            throw new ApiError(409,"EMPLOYEE_INACTIVE","关联员工已停用，不能归档合同");
        if(founder != "FOUNDER".equals(row.get("role")))
            throw new ApiError(409,"PROOF_ROLE_MISMATCH",founder?"创始人任职证明仅可关联创始人账号":"劳动合同仅可关联非创始人员工");
    }

    public String employeeStatus(Actor actor,String employee){
        return String.valueOf(db.one("SELECT status FROM users WHERE company_id=? AND id=? FOR SHARE",actor.company(),employee).get("status"));
    }

    /** 新建员工前核对身份证、手机号、账号占用和同名情况，避免创建后才因唯一约束回滚。 */
    public Map<String,Object> userMatches(Actor actor,String card,String phone,String account,String name){
        return db.one("""
            SELECT
              (SELECT id FROM users WHERE company_id=? AND id_card_number=nullif(?,'') LIMIT 1) AS card_id,
              (SELECT name FROM users WHERE company_id=? AND id_card_number=nullif(?,'') LIMIT 1) AS card_name,
              (SELECT id FROM users WHERE company_id=? AND phone=nullif(?,'') LIMIT 1) AS phone_id,
              (SELECT name FROM users WHERE company_id=? AND phone=nullif(?,'') LIMIT 1) AS phone_name,
              (SELECT id FROM users WHERE company_id=? AND account=nullif(?,'') LIMIT 1) AS account_id,
              (SELECT count(*) FROM users WHERE company_id=? AND name=nullif(?,'')) AS same_name
            """,actor.company(),card,actor.company(),card,actor.company(),phone,actor.company(),phone,
            actor.company(),account,actor.company(),name);
    }
    public Map<String,Object> valid(Actor a,String batch,String item,int version){
        var row=db.one("""
            SELECT attachment_id,matched_employee_id,extracted_fields,version,status FROM hr_contract_intake_items
            WHERE company_id=? AND batch_id=? AND id=? FOR UPDATE
            """,a.company(),batch,item);
        if(!"VALID".equals(row.get("status"))||version!=(int)row.get("version"))throw ApiError.conflict();
        return row;
    }
    public void bindPreview(Actor actor,String employee,String original,String pdf){
        Db.conflict(db.update("""
            INSERT INTO signed_original_previews(company_id,employee_id,original_id,pdf_id)
            SELECT o.company_id,?,o.id,p.id FROM attachments o JOIN attachments p
              ON (p.company_id,p.owner_id)=(o.company_id,o.owner_id)
            WHERE o.company_id=? AND o.owner_id=? AND o.id=? AND p.id=?
              AND o.contract_intake AND p.contract_intake AND o.storage_state='READY' AND p.storage_state='READY'
              AND p.content_type='application/pdf' AND o.content_type<>'application/pdf'
            """,employee,actor.company(),actor.id(),original,pdf));
    }
    public void requireEmployee(Actor actor,String employee){
        db.one("SELECT id FROM users WHERE company_id=? AND id=?",actor.company(),employee);
    }
    public void attach(Actor a,String employee,int version){
        var user=db.one("SELECT version FROM users WHERE company_id=? AND id=? FOR SHARE",a.company(),employee);
        if((int)user.get("version")!=version)throw ApiError.conflict();
    }
    public void committed(Actor a,String item,String employee,String contract,Map<String,Object> edited){
        Db.conflict(db.update("""
            UPDATE hr_contract_intake_items SET committed_employee_id=?,committed_contract_id=?,edited_fields=?::jsonb,
              status='COMMITTED',selected=true,updated_at=now(),version=version+1 WHERE company_id=? AND id=? AND status='VALID'
            """,employee,contract,db.write(edited),a.company(),item));
    }
    public void complete(Actor a,String batch,int count){
        Db.conflict(db.update("UPDATE hr_contract_intake_batches SET status='COMMITTED',updated_at=now() WHERE id=? AND company_id=?",batch,a.company()));
        db.audit(a,"CONTRACT_INTAKE_COMMITTED",batch,null,Map.of("contracts",count),"确认合同录入");
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Map<String,Object> archive(Actor a,String employee){
        var person=db.one("""
            SELECT u.id,u.account,u.phone,u.name,u.gender,u.id_card_number,u.business_position,u.department_id,u.team_id,u.job_title,
              r.manager_id,m.name AS manager_name,t.name AS team_name,u.role,u.status,u.version,d.name AS department,
              coalesce(ed.duties,'') duties,coalesce(ed.version,0) AS "dutiesVersion",
              coalesce(es.monthly_salary::text,'') AS salary,coalesce(es.version,0) AS "salaryVersion"
            FROM users u LEFT JOIN departments d ON d.company_id=u.company_id AND d.id=u.department_id
              LEFT JOIN teams t ON t.company_id=u.company_id AND t.id=u.team_id
              LEFT JOIN reporting_relations r ON r.company_id=u.company_id AND r.employee_id=u.id
              LEFT JOIN users m ON m.company_id=u.company_id AND m.id=r.manager_id
              LEFT JOIN employee_duties ed ON ed.company_id=u.company_id AND ed.employee_id=u.id
              LEFT JOIN employee_salaries es ON es.company_id=u.company_id AND es.employee_id=u.id
            WHERE u.company_id=? AND u.id=?
            """,a.company(),employee);
        var card=Objects.toString(person.remove("id_card_number"),"");
        person.put("hasIdCard",!card.isBlank());person.put("age",EmployeeIdentity.age(card));
        person.put("maskedIdCard",card.length()==18?card.substring(0,3)+"***********"+card.substring(14):"");
        var files=new ArrayList<Map<String,Object>>();
        files.add(Map.of("source","BASIC","id","basic","title","员工基本信息表","filename",person.get("name")+"-员工基本信息表.docx"));
        files.addAll(db.rows("""
            SELECT c.id,c.title,c.attachment_id AS "attachmentId",f.filename,f.content_type AS "contentType",
              coalesce(f.size_bytes,octet_length(f.data)) AS "sizeBytes",c.starts_on::text AS "startsOn",c.ends_on::text AS "endsOn",
              c.status,c.version,c.signed_on AS "signedOn",c.monthly_salary::text AS "monthlySalary",
              f.created_at AS "uploadedAt",CASE WHEN f.contract_intake AND f.signed_for IS NULL
                AND NOT EXISTS(SELECT 1 FROM signed_original_previews v WHERE v.original_id=f.id) THEN 'INTAKE' ELSE 'ARCHIVE' END source
            FROM employee_contracts c JOIN attachments f ON f.company_id=c.company_id AND f.id=c.attachment_id
            WHERE c.company_id=? AND c.employee_id=? ORDER BY c.created_at DESC,c.id
            """,a.company(),employee));
        files.addAll(db.rows("""
            SELECT 'draft' AS id,'DRAFT' AS source,coalesce(title,'未签合同草稿') title,status,version,
              starts_on::text AS "startsOn",ends_on::text AS "endsOn",pdf_attachment_id AS "attachmentId"
            FROM employee_contract_drafts WHERE company_id=? AND employee_id=? AND status IN ('DRAFT','PENDING_SIGNATURE')
            """,a.company(),employee));
        return Map.of("employee",person,"duties",person.remove("duties"),"dutiesVersion",person.remove("dutiesVersion"),
            "salary",person.get("salary"),"salaryVersion",person.get("salaryVersion"),"files",files);
    }
}
