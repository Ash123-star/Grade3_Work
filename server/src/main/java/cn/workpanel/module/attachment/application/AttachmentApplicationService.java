package cn.workpanel.module.attachment.application;
import cn.workpanel.core.*;
import cn.workpanel.module.memory.application.*;
import cn.workpanel.module.memory.infrastructure.*;

import cn.workpanel.*;
import cn.workpanel.shared.api.ActorContext;
import cn.workpanel.module.procedure.api.ProcedureAccess;
import cn.workpanel.shared.application.CurrentActors;
import cn.workpanel.shared.application.AiFilePolicy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import java.util.*;

/** 私有上传、正式用途绑定和受保护读取；管理角色不获得私人材料读取特权。 */
@Service
public class AttachmentApplicationService {
    private final cn.workpanel.module.organization.application.HrAccess hr; private final Db db;private final Business business;private final CurrentActors actors;private final ProcedureAccess procedures;private final BinaryFiles files;private final GeneratedSourcePolicy generatedPolicy;
    private final cn.workpanel.module.customer.api.CustomerProgressFileAccess customerFiles;
    public AttachmentApplicationService(cn.workpanel.module.organization.application.HrAccess hr,Db db,Business business,CurrentActors actors,ProcedureAccess procedures,BinaryFiles files,GeneratedSourcePolicy generatedPolicy,cn.workpanel.module.customer.api.CustomerProgressFileAccess customerFiles){this.hr=hr;this.db=db;this.business=business;this.actors=actors;this.procedures=procedures;this.files=files;this.generatedPolicy=generatedPolicy;this.customerFiles=customerFiles;}
    public Map<String,Object> upload(ActorContext context,Object source){
        return upload(context,source,"");
    }
    /** 可选AI用途仅收窄格式，不改变附件默认私有性；普通上传保持兼容。 */
    public Map<String,Object> upload(ActorContext context,Object source,String purpose){
        Actor a=actors.fresh(context);
        if(!Set.of("","AI_WORK").contains(purpose))throw ApiError.bad("INVALID_PURPOSE","请选择有效的材料用途");
        if("AI_WORK".equals(purpose)&&source instanceof MultipartFile f)AiFilePolicy.size(f.getSize());
        if(!(source instanceof MultipartFile file)||file.isEmpty()||file.getSize()>10*1024*1024)throw ApiError.bad("INVALID_FILE","文件大小应在 1 字节至 10MB 之间");
        String name=Optional.ofNullable(file.getOriginalFilename()).orElse("attachment").replaceAll("[\\\\/\\r\\n]","_");if(name.length()>200)name=name.substring(name.length()-200);
        try{byte[] bytes=file.getBytes();
            if("AI_WORK".equals(purpose))AiFilePolicy.validate(name,bytes);
            actors.fresh(a);var receipt=files.save(a,name,bytes);actors.fresh(a);return receipt;
        }catch(java.io.IOException e){throw new ApiError(422,"FILE_UNREADABLE","文件暂时无法读取");}
    }
    public void requireNonContract(String id){if(hr.isContract(id))throw ApiError.notFound();}
    public byte[] download(ActorContext a,String id){return (byte[])read(actors.fresh(a),id).get("data");}
    public Map<String,Object> read(Actor actor,String id){var f=metadata(actor,id);byte[] bytes=files.bytes(f);metadata(actor,id);f.put("data",bytes);return f;}
    public Map<String,Object> metadata(Actor actor,String id){
        Actor a=actors.fresh(actor);var f=db.one("SELECT * FROM attachments WHERE company_id=? AND id=? AND storage_state='READY' AND (expires_at IS NULL OR expires_at>now())",a.company(),id);
        // 客户跟进权限优先于上传者特权；读取前后均由 read() 重新执行。
        if(customerFiles.bound(a.company(),id)){customerFiles.requireRead(a,id);return f;}
        if(f.get("task_id")==null&&db.count("SELECT count(*) FROM attachment_bindings WHERE company_id=? AND attachment_id=? AND resource_type='WORK'",a.company(),id)>0
            &&db.count("SELECT count(*) FROM attachment_bindings b JOIN ai_work_items w ON w.company_id=b.company_id AND w.id=b.resource_id WHERE b.company_id=? AND b.attachment_id=? AND b.resource_type='WORK' AND w.deleted_at IS NULL",a.company(),id)==0
            &&db.count("SELECT count(*) FROM attachment_bindings WHERE company_id=? AND attachment_id=? AND resource_type IN ('PROCEDURE','DELIVERY')",a.company(),id)==0
            &&db.count("SELECT count(*) FROM users WHERE company_id=? AND profile->>'avatarAttachmentId'=?",a.company(),id)==0)throw new ApiError(404,"NOT_FOUND","内容不存在或已清除");
        if(hr.isContract(id)){hr.attachment(a,id);return f;}
        if(db.count("SELECT count(*) FROM member_import_batches WHERE company_id=? AND attachment_id=?",a.company(),id)>0){hr.require(a);return f;}
        if(db.count("SELECT count(*) FROM customer_import_batches WHERE company_id=? AND attachment_id=?",a.company(),id)>0){if(!"FOUNDER".equals(a.role()))throw ApiError.forbidden();return f;}
        boolean visible=a.id().equals(f.get("owner_id"));
        if(!visible){
            var owner=db.one("SELECT * FROM users WHERE id=? AND company_id=?",f.get("owner_id"),a.company());
            visible=(a.canSeeUser(owner)||Business.reportingAncestor(db,a,Db.str(owner,"id")))&&id.equals(Db.str(db.read(owner.get("profile")),"avatarAttachmentId"));
            if(!visible&&f.get("task_id")!=null){try{var t=business.task(a,Db.str(f,"task_id"),false);visible=Business.strings(db.read(t.get("body")),"attachments").contains(id);}catch(ApiError ignored){}}
            if(!visible)for(var binding:db.rows("SELECT resource_type,resource_id FROM attachment_bindings WHERE company_id=? AND attachment_id=?",a.company(),id)){
                try{
                    if("PROCEDURE".equals(binding.get("resource_type")))visible=Business.strings(procedures.get(a,Db.str(binding,"resource_id")),"attachmentIds").contains(id);
                    if("DELIVERY".equals(binding.get("resource_type"))){var delivery=db.one("SELECT task_id FROM task_deliveries WHERE company_id=? AND id=?",a.company(),binding.get("resource_id"));business.task(a,Db.str(delivery,"task_id"),false);visible=true;}
                }catch(ApiError ignored){}
                if(visible)break;
            }
        }
        if(!visible){if(f.get("task_id")!=null)business.task(a,Db.str(f,"task_id"),false);throw ApiError.forbidden();}generatedPolicy.attachment(a,id);return f;
    }
    public Map<String,Object> owned(Actor a,String id){if(hr.isContract(id)||customerFiles.bound(a.company(),id)||importArchive(a.company(),id))throw ApiError.forbidden();var f=metadata(a,id);if(!a.id().equals(f.get("owner_id")))throw ApiError.forbidden();return read(a,id);}
    private boolean importArchive(String company,String id){
        return db.count("SELECT count(*) FROM member_import_batches WHERE company_id=? AND attachment_id=?",company,id)>0
            ||db.count("SELECT count(*) FROM customer_import_batches WHERE company_id=? AND attachment_id=?",company,id)>0;
    }
    public List<Map<String,Object>> intake(Actor a,List<String> ids){
        if(ids.size()>AiFilePolicy.FILES)throw ApiError.bad("FILE_LIMIT","一次最多添加 5 份材料");long total=0;var files=new ArrayList<Map<String,Object>>();
        for(String id:ids){var f=owned(a,id);byte[] bytes=(byte[])f.get("data");AiFilePolicy.validate(Db.str(f,"filename"),bytes);total+=bytes.length;files.add(f);}
        if(total>AiFilePolicy.TOTAL_BYTES)throw ApiError.bad("FILE_LIMIT","材料总大小不能超过 30MB");return files;
    }
    @Transactional public void bind(Actor a,String attachment,String type,String id){db.one("SELECT id FROM attachments WHERE company_id=? AND id=? AND storage_state='READY' AND (expires_at IS NULL OR expires_at>now()) AND NOT EXISTS(SELECT 1 FROM generated_files g WHERE g.attachment_id=attachments.id) FOR UPDATE",a.company(),attachment);if(customerFiles.bound(a.company(),attachment)||importArchive(a.company(),attachment))throw new ApiError(409,"ATTACHMENT_BOUND","附件已关联业务归档");var f=metadata(a,attachment);if(hr.isContract(attachment))throw ApiError.forbidden();if(!a.id().equals(f.get("owner_id")))throw ApiError.forbidden();db.update("INSERT INTO attachment_bindings(company_id,attachment_id,resource_type,resource_id) VALUES (?,?,?,?) ON CONFLICT DO NOTHING",a.company(),attachment,type,id);}
    public static String hash(byte[] bytes){return Db.hash(bytes);}
}
