package cn.workpanel.module.customer.application;
import cn.workpanel.core.*;
import cn.workpanel.module.memory.application.*;
import cn.workpanel.module.memory.infrastructure.*;

import cn.workpanel.*;
import cn.workpanel.module.customer.domain.*;
import cn.workpanel.module.customer.infrastructure.CustomerSharingRepository;
import cn.workpanel.module.customer.infrastructure.CustomerProgressAttachmentRepository;
import cn.workpanel.shared.application.CommandKeys;
import cn.workpanel.shared.application.CurrentActors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.util.*;

/** 客户条目权限边界；列表/详情不通过角色快照或客户端字段控制可见性。 */
@Service
@Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
public class CustomerSharingService {
    private final CustomerRepository customers;
    private final CustomerSharingRepository sharing;
    private final CurrentActors actors;
    private final CommandKeys keys;
    private final CustomerProgressAttachmentRepository files;
    public CustomerSharingService(CustomerRepository customers,CustomerSharingRepository sharing,CurrentActors actors,CommandKeys keys,CustomerProgressAttachmentRepository files) {
        this.customers=customers;this.sharing=sharing;this.actors=actors;this.keys=keys;this.files=files;
    }
    private Set<String> access(Actor a,String id) {
        customers.get(a,id);
        var resources=sharing.grants(a,id);
        if(!CustomerSharing.founder(a)&&resources.isEmpty()) throw ApiError.notFound();
        return resources;
    }
    public Map<String,Object> list(Actor request,String search,String kind,int cursor,int limit) {
        return list(request,search,kind,Map.of(),cursor,limit);
    }
    public Map<String,Object> list(Actor request,String search,String kind,Map<String,String> filters,int cursor,int limit) {
        Actor a=actors.fresh(request);Business.page(cursor,limit);
        return customers.directory(a,search,kind,filters,cursor,limit);
    }
    public Map<String,Object> detail(Actor request,String id) {
        Actor a=actors.fresh(request);var resources=access(a,id);
        boolean founder=CustomerSharing.founder(a);
        var result=new LinkedHashMap<String,Object>();
        var profile=customers.get(a,id);
        result.put("expectedVersion",profile.get("version"));
        result.put("customer",founder?profile:CustomerSharing.project(profile,resources));
        if(!founder)result.put("editableFields",resources.stream().filter(k->k.startsWith("field:")).map(k->k.substring(6))
            .filter(k->CustomerProfileFields.COLUMNS.containsKey(k)||Set.of("name","email","phone","note","contacts").contains(k)).sorted().toList());
        if(founder||a.admin()) {
            result.put("membership",customers.membership(a,id));
            result.put("benefits",customers.benefits(a,id));
        }
        result.put("entries",sharing.entries(a,id).stream().filter(r->founder||resources.contains("entry:"+r.get("id"))).toList());
        result.put("progress",visibleProgress(a,id,resources));
        return result;
    }
    public Map<String,Object> external(Actor request,String external) {
        Actor a=actors.fresh(request);CustomerSharing.requireFounder(a);
        return customers.byExternal(a,external);
    }
    private List<Map<String,Object>> visibleProgress(Actor a,String id,Set<String> resources) {
        return customers.progress(a,id).stream().filter(r->CustomerSharing.founder(a)||a.id().equals(r.get("actorId"))||resources.contains("progress:"+r.get("id"))).map(r->withFiles(a,r)).toList();
    }
    private Map<String,Object> withFiles(Actor a,Map<String,Object> progress) {
        var result=new LinkedHashMap<>(progress);
        result.put("attachments",files.list(a,Db.str(progress,"id")));
        return result;
    }
    public List<Map<String,Object>> progress(Actor request,String id) {
        Actor a=actors.fresh(request);return visibleProgress(a,id,access(a,id));
    }
    public List<Map<String,Object>> grants(Actor request,String id) {
        Actor a=actors.fresh(request);CustomerSharing.requireFounder(a);access(a,id);
        return sharing.grantsForFounder(a,id);
    }
    @Transactional
    public Map<String,Object> saveEntry(Actor request,String customer,String id,Map<String,Object> body,String key) {
        Actor a=actors.fresh(request);CustomerSharing.requireFounder(a);
        Db.fields(body,"title","content","version");
        String title=Db.required(body,"title"),content=Db.required(body,"content");
        if(title.length()>100||content.length()>4000) throw ApiError.bad("INVALID_ENTRY","标题最多100字，正文最多4000字");
        int version=Db.version(body);
        if(id==null&&version!=0||id!=null&&version<1) throw ApiError.conflict();
        var customerRow=sharing.lock(a,customer);
        requireOpen(customerRow);
        if(id==null&&key!=null) {
            if(!key.matches("[A-Za-z0-9:_.-]{1,128}")) throw ApiError.bad("INVALID_IDEMPOTENCY_KEY","需要有效的请求标识");
            var receipt=keys.execute(a,"CUSTOMER_ENTRY_CREATE",key,Map.of("customerId",customer,"body",body),()->{
                var saved=persistEntry(a,customer,"ent_"+Db.id(),title,content,version,customerRow);
                return Map.of("id",Db.str(saved,"id"));
            });
            return sharing.entries(a,customer).stream().filter(e->receipt.get("id").equals(e.get("id"))).findFirst().orElseThrow(ApiError::notFound);
        }
        return persistEntry(a,customer,id==null?"ent_"+Db.id():id,title,content,version,customerRow);
    }
    private Map<String,Object> persistEntry(Actor a,String customer,String id,String title,String content,int version,Map<String,Object> customerRow) {
        var saved=sharing.save(a,customer,id,title,content,version);
        sharing.bump(a,customer,((Number)customerRow.get("version")).intValue());
        customers.audit(a,"CUSTOMER_ENTRY_SAVED",Db.str(saved,"id"),null,saved,"");
        return saved;
    }
    @Transactional
    public Map<String,Object> grant(Actor request,String id,String user,Map<String,Object> body) {
        Actor a=actors.fresh(request);CustomerSharing.requireFounder(a);
        Db.fields(body,"version","resources");int version=Db.version(body);
        var resources=CustomerSharing.resources(body.get("resources"));
        var current=sharing.lock(a,id);
        if(version!=((Number)current.get("version")).intValue()) throw ApiError.conflict();
        // 撤权无需接收人仍在职，允许清理已停用账号的旧授权。
        if(!resources.isEmpty()) sharing.recipient(a,user);
        var valid=new HashSet<String>();
        CustomerSharing.FIELDS.forEach(f->valid.add("field:"+f));
        if(customers.get(a,id).get("contacts") instanceof List<?> contacts) for(Object c:contacts)
            if(c instanceof Map<?,?> contact)valid.add("contact:"+contact.get("id"));
        sharing.entries(a,id).forEach(r->valid.add("entry:"+r.get("id")));
        customers.progress(a,id).forEach(r->valid.add("progress:"+r.get("id")));
        if(!valid.containsAll(resources)) throw ApiError.bad("INVALID_RESOURCES","条目不存在或不属于当前客户");
        sharing.replace(a,id,user,resources);sharing.bump(a,id,version);
        customers.audit(a,"CUSTOMER_GRANTS_CHANGED",id,null,Map.of("recipientId",user,"resources",resources),"");
        return Map.of("version",version+1,"recipientId",user,"resources",resources);
    }
    @Transactional
    public Map<String,Object> addProgress(Actor request,String id,Map<String,Object> body,String key) {
        Actor a=actors.fresh(request);
        sharing.lock(a,id);access(a,id);
        Db.fields(body,"stage","note","attachmentIds","followUpType","nextFollowUpAt");
        String type=body.containsKey("followUpType")?Db.required(body,"followUpType"):"OTHER";
        if(!Set.of("PHONE","WECHAT","VISIT","BANQUET","EVENT","CALLBACK","OTHER").contains(type))throw ApiError.bad("INVALID_PROGRESS","未知跟进方式");
        java.time.OffsetDateTime next;
        try { next=body.get("nextFollowUpAt")==null?null:java.time.OffsetDateTime.parse(Db.str(body,"nextFollowUpAt")); }
        catch(java.time.DateTimeException ex){throw ApiError.bad("INVALID_PROGRESS","下次跟进时间须含时区");}
        var attachmentIds=CustomerSharing.attachments(body.get("attachmentIds"));
        if(body.get("note")!=null&&!(body.get("note") instanceof String)) throw ApiError.bad("INVALID_PROGRESS","说明必须为文本");
        String stage=Db.required(body,"stage"),note=body.get("note")==null?"":Db.str(body,"note").trim();
        if(stage.length()>100||note.length()>1000) throw ApiError.bad("INVALID_PROGRESS","阶段最多100字，说明最多1000字");
        if(key==null||!key.matches("[A-Za-z0-9:_.-]{1,128}")) throw ApiError.bad("INVALID_IDEMPOTENCY_KEY","跟进需要有效的Idempotency-Key");
        var receipt=keys.execute(a,"CUSTOMER_PROGRESS_ADD",key,Map.of("customerId",id,"body",body),()->{
            requireOpen(customers.lock(a,id));
            var saved=customers.addProgress(a,id,stage,note,type,next);
            files.bind(a,Db.str(saved,"id"),attachmentIds);
            customers.audit(a,"CUSTOMER_PROGRESS_ADDED",Db.str(saved,"id"),null,saved,"");
            return Map.of("id",Db.str(saved,"id"));
        });
        return withFiles(a,customers.progressEntry(a,id,Db.str(receipt,"id")));
    }
    private static void requireOpen(Map<String,Object> customer) {
        if("ARCHIVED".equals(customer.get("status"))) throw new ApiError(409,"CUSTOMER_ARCHIVED","客户已归档");
    }
}
