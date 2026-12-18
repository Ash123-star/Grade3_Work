package cn.workpanel.module.customer.infrastructure;
import cn.workpanel.core.*;
import cn.workpanel.module.memory.application.*;
import cn.workpanel.module.memory.infrastructure.*;

import cn.workpanel.*;
import org.springframework.stereotype.Repository;
import java.util.*;

@Repository
public class CustomerProgressAttachmentRepository {
    private final Db db;
    public CustomerProgressAttachmentRepository(Db db) { this.db=db; }
    public boolean bound(String company,String attachment) {
        return db.count("SELECT count(*) FROM customer_progress_attachments WHERE company_id=? AND attachment_id=?",company,attachment)>0
            || pending(company,attachment)||participationBound(company,attachment);
    }
    public boolean pending(String company,String attachment){
        return db.count("SELECT count(*) FROM customer_progress_pending_attachments WHERE company_id=? AND attachment_id=?",company,attachment)>0;
    }
    public boolean mayReadPending(Actor a,String attachment){
        return db.count("""
            SELECT count(*) FROM customer_progress_pending_attachments p
            JOIN review_requests r ON (r.company_id,r.id)=(p.company_id,p.review_request_id)
            WHERE p.company_id=? AND p.attachment_id=? AND r.status='PENDING' AND (r.applicant_id=? OR EXISTS
                (SELECT 1 FROM review_steps s WHERE s.company_id=r.company_id AND s.request_id=r.id AND s.state='PENDING' AND s.reviewer_id=? AND EXISTS(SELECT 1 FROM customer_review_routes x WHERE x.request_id=r.id AND x.reviewer_id=s.reviewer_id)))
            """,a.company(),attachment,a.id(),a.id())>0;
    }
    public void reserve(Actor a,String review,List<String> ids){
        for(String id:ids)db.update("INSERT INTO customer_progress_pending_attachments(company_id,review_request_id,attachment_id) VALUES (?,?,?)",a.company(),review,id);
    }
    public void transfer(Actor a,String review,String progress,List<String> ids){
        var reserved=db.rows("""
            SELECT f.id FROM customer_progress_pending_attachments p JOIN attachments f ON (f.company_id,f.id)=(p.company_id,p.attachment_id)
            WHERE p.company_id=? AND p.review_request_id=? AND f.owner_id=? AND f.storage_state='READY'
            ORDER BY f.id FOR UPDATE OF f
            """,a.company(),review,a.id()).stream().map(r->Db.str(r,"id")).toList();
        if(!new TreeSet<>(ids).equals(new TreeSet<>(reserved)))throw new ApiError(409,"INVALID_ATTACHMENTS","跟进附件已失效");
        db.update("DELETE FROM customer_progress_pending_attachments WHERE company_id=? AND review_request_id=?",a.company(),review);
        bind(a,progress,ids);
    }
    public boolean participationBound(String company,String attachment) {
        return db.count("SELECT count(*) FROM customer_participation_attachments WHERE company_id=? AND attachment_id=?",company,attachment)>0;
    }
    public Map<String,Object> participation(Actor a,String attachment) {
        return db.one("SELECT b.customer_id,d.owner_id,d.id,(d.owner_id=? OR EXISTS(SELECT 1 FROM offline_delivery_participants p WHERE p.company_id=d.company_id AND p.delivery_id=d.id AND p.employee_id=?)) AS involved FROM customer_participation_attachments b JOIN offline_deliveries d ON (d.company_id,d.id)=(b.company_id,b.delivery_id) WHERE b.company_id=? AND b.attachment_id=?",a.id(),a.id(),a.company(),attachment);
    }
    public Map<String,Object> progress(Actor a,String attachment) {
        return db.one("SELECT p.id,p.customer_id,p.actor_id FROM customer_progress_attachments f JOIN customer_progress p ON p.company_id=f.company_id AND p.id=f.progress_id WHERE f.company_id=? AND f.attachment_id=?",a.company(),attachment);
    }
    public void bind(Actor a,String progress,List<String> ids) {
        bind(a,progress,null,ids);
    }
    public void bindParticipation(Actor a,String customer,String delivery,List<String> ids) {
        bind(a,delivery,customer,ids);
    }
    public List<Map<String,Object>> lockPrivate(Actor a,List<String> ids) {
        var result=new ArrayList<Map<String,Object>>();
        for(String id:new TreeSet<>(ids)) {
            var rows=db.rows("SELECT filename,size_bytes,owner_id,task_id,expires_at FROM attachments WHERE company_id=? AND id=? AND storage_state='READY' AND (expires_at IS NULL OR expires_at>now()) FOR UPDATE",a.company(),id);
            if(rows.isEmpty()) throw ApiError.notFound();
            var f=rows.getFirst();
            if(!a.id().equals(f.get("owner_id"))) throw ApiError.forbidden();
            if(f.get("task_id")!=null||f.get("expires_at")!=null
                ||bound(a.company(),id)
                ||db.count("SELECT count(*) FROM attachment_bindings WHERE attachment_id=?",id)>0
                ||db.count("SELECT count(*) FROM hr_reserved_attachments WHERE attachment_id=?",id)>0
                ||db.count("SELECT count(*) FROM generated_files WHERE attachment_id=?",id)>0
                ||db.count("SELECT count(*) FROM users WHERE company_id=? AND profile->>'avatarAttachmentId'=?",a.company(),id)>0)
                throw new ApiError(409,"ATTACHMENT_BOUND","附件已占用或不是可关联的私有上传文件");
            result.add(Map.of("id",id,"filename",f.get("filename"),"size",f.get("size_bytes")));
        }
        return result;
    }
    private void bind(Actor a,String progress,String customer,List<String> ids) {
        lockPrivate(a,ids);
        for(String id:ids){
            if(customer==null)db.update("INSERT INTO customer_progress_attachments(company_id,progress_id,attachment_id) VALUES (?,?,?)",a.company(),progress,id);
            else db.update("INSERT INTO customer_participation_attachments(company_id,customer_id,delivery_id,attachment_id) VALUES (?,?,?,?)",a.company(),customer,progress,id);
        }
    }
    public List<Map<String,Object>> list(Actor a,String progress) {
        return db.rows("SELECT f.id,f.filename,f.size_bytes AS size FROM customer_progress_attachments b JOIN attachments f ON f.company_id=b.company_id AND f.id=b.attachment_id WHERE b.company_id=? AND b.progress_id=? ORDER BY f.id",a.company(),progress);
    }
}
