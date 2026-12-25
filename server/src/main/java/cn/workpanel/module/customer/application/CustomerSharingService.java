package cn.workpanel.module.customer.application;
import cn.workpanel.core.*;
import cn.workpanel.module.memory.application.*;
import cn.workpanel.module.memory.infrastructure.*;

import cn.workpanel.*;
import cn.workpanel.module.customer.domain.*;
import cn.workpanel.module.customer.infrastructure.CustomerSharingRepository;
import cn.workpanel.module.customer.infrastructure.CustomerProgressAttachmentRepository;
import cn.workpanel.module.task.infrastructure.CustomerTaskLinks;
import cn.workpanel.shared.application.CommandKeys;
import cn.workpanel.shared.application.CurrentActors;
import cn.workpanel.module.customer.api.CustomerRoutingChanged;
import cn.workpanel.module.commerce.api.MemberValueProjection;
import cn.workpanel.module.review.application.ReviewApplicationService;
import org.springframework.context.ApplicationEventPublisher;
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
    private final ApplicationEventPublisher events;
    private final CustomerTaskLinks taskLinks;
    private final MemberValueProjection memberValue;
    private final ReviewApplicationService reviews;
    public CustomerSharingService(CustomerRepository customers,CustomerSharingRepository sharing,CurrentActors actors,CommandKeys keys,CustomerProgressAttachmentRepository files,ApplicationEventPublisher events,CustomerTaskLinks taskLinks,MemberValueProjection memberValue,ReviewApplicationService reviews) {
        this.reviews=reviews;
        this.customers=customers;this.sharing=sharing;this.actors=actors;this.keys=keys;this.files=files;
        this.events=events;this.taskLinks=taskLinks;this.memberValue=memberValue;
    }
    public List<Map<String,Object>> plans(Actor request,int cursor,int limit){
        Business.page(cursor,limit);return sharing.plans(actors.fresh(request),cursor,limit);
    }
    public Map<String,Object> linkedTasks(Actor request,String customer,int cursor,int limit) {
        Actor a=actors.fresh(request);Business.page(cursor,limit);customers.get(a,customer);
        if(!CustomerSharing.canReadAll(a)&&sharing.grants(a,customer).isEmpty())throw ApiError.notFound();
        return taskLinks.page(a,customer,cursor,limit);
    }
    public Map<String,Object> linkedTask(Actor request,String customer,String task) {
        Actor a=actors.fresh(request);customers.get(a,customer);
        if(!CustomerSharing.canReadAll(a)&&sharing.grants(a,customer).isEmpty())throw ApiError.notFound();
        return taskLinks.detail(a,customer,task);
    }
    public List<Map<String,Object>> taskLabels(Actor request,String customer) {
        Actor a=actors.fresh(request);CustomerSharing.requireFounder(a);customers.get(a,customer);
        return taskLinks.choices(a,customer);
    }
    @Transactional public Map<String,Object> bindTaskLabel(Actor request,String customer,String label,Map<String,Object> body) {
        Actor a=actors.fresh(request);CustomerSharing.requireFounder(a);
        Db.fields(body,"version","bound");int version=Db.version(body);
        if(!(body.get("bound") instanceof Boolean bound))throw ApiError.bad("INVALID_LABEL","需要绑定状态");
        requireOpen(sharing.lock(a,customer));taskLinks.bind(a,customer,label,version,bound);
        var result=Map.<String,Object>of("labelId",label,"bound",bound,"version",version+1);
        customers.audit(a,"CUSTOMER_TASK_LABEL_CHANGED",customer,null,result,"");
        return result;
    }
    public Map<String,Object> discovery(Actor request,String search,int cursor,int limit){
        Actor a=actors.fresh(request);Business.page(cursor,limit);
        if(a.admin())throw ApiError.forbidden();
        if(search.isBlank()||search.length()>100)throw ApiError.bad("INVALID_SEARCH","请填写1至100字的客户名称");
        return sharing.discovery(a,search.trim(),cursor,limit);
    }
    @Transactional public Map<String,Object> reassignReviewer(Actor request,String id,Map<String,Object> body,String key){
        Actor a=actors.fresh(request);CustomerSharing.requireFounder(a);
        Db.fields(body,"founderId","version","reason");
        String founder=Db.required(body,"founderId"),reason=Db.required(body,"reason");
        if(reason.length()>500)throw ApiError.bad("INVALID_FIELD","原因最多500字");
        int version=Db.version(body);
        return keys.execute(a,"CRM_REVIEW_SUCCESSOR",key,Map.of("customer",id,"body",body),()->{
            requireOpen(sharing.lock(a,id));
            var prior=sharing.takeOver(a,id,founder,version);
            customers.audit(a,"CUSTOMER_REVIEW_SUCCESSOR",id,prior,body,reason);
            events.publishEvent(new CustomerRoutingChanged(a,id));
            return Map.of("reviewFounderId",founder,"version",version+1);
        });
    }
    @Transactional public Map<String,Object> revoke(Actor request,String id,String window,Map<String,Object> body,String key){
        Actor a=actors.fresh(request);CustomerSharing.requireFounder(a);
        Db.fields(body,"version","reason");String reason=Db.required(body,"reason");
        if(reason.length()>500)throw ApiError.bad("INVALID_FIELD","原因最多500字");
        int version=Db.version(body);
        return keys.execute(a,"CRM_REVOKE",key,Map.of("customer",id,"window",window,"body",body),()->{
            requireOpen(sharing.lock(a,id));
            sharing.bump(a,id,version);
            sharing.revoke(a,id,window);
            customers.audit(a,"CUSTOMER_SHARE_REVOKED",id,null,Map.of("window",window),reason);
            events.publishEvent(new CustomerRoutingChanged(a,id));
            return Map.of("version",version+1);
        });
    }
    private Set<String> access(Actor a,String id) {
        customers.get(a,id);
        var resources=sharing.readable(a,id);
        if(!CustomerSharing.canReadAll(a)&&resources.isEmpty()) throw ApiError.notFound();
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
        Actor a=actors.fresh(request);
        boolean founder=CustomerSharing.founder(a),readAll=CustomerSharing.canReadAll(a);
        var result=new LinkedHashMap<String,Object>();
        if(!founder)result.putAll(sharing.accessClock(a,id));
        var resources=access(a,id);
        var profile=customers.get(a,id);
        boolean active=!"ARCHIVED".equals(profile.get("status"));
        boolean assigned=founder||sharing.assigned(a,id);
        var editable=founder||!active?Set.<String>of():sharing.editable(a,id);
        result.put("readOnly",!active);
        result.put("canEditProfile",active&&founder);
        result.put("canAppendProgress",active&&CustomerFollowupRevision.allowed(sharing,a,id));
        result.put("canReadLinkedTasks",founder||resources.contains("collection:tasks")||resources.stream().anyMatch(k->k.startsWith("task:")));
        result.put("canProposeEntry",active&&assigned);
        result.put("expectedVersion",profile.get("version"));
        var visibleCustomer=readAll?profile:CustomerSharing.project(profile,resources);
        result.put("customer",visibleCustomer);
        result.put("memberValueEnabled",founder||resources.contains("collection:memberSummary")||resources.contains("collection:memberHistory")
            ||resources.stream().anyMatch(k->k.startsWith("memberHistoryBefore:")));
        result.putAll(memberValue.visibleFields(a,id,resources));
        if(!founder)result.put("editableFields",!active?List.of():(assigned?CustomerSharing.EDITABLE_FIELDS:editable.stream()
            .filter(k->k.startsWith("field:")).map(k->k.substring(6)).filter(CustomerSharing.EDITABLE_FIELDS::contains)
            .collect(java.util.stream.Collectors.toSet())).stream().sorted().toList());
        if(founder||assigned||resources.contains("collection:memberSummary"))
            result.put("memberPeriod",sharing.period(a,id));
        var entries=sharing.entries(a,id).stream().filter(r->readAll||resources.contains("collection:entries")||resources.contains("entry:"+r.get("id"))).toList();
        result.put("entries",entries);
        result.put("editableEntryIds",entries.stream().filter(r->active&&(founder||assigned||editable.contains("collection:entries")||editable.contains("entry:"+r.get("id")))).map(r->r.get("id")).toList());
        if(visibleCustomer.get("contacts") instanceof List<?> contacts)
            result.put("editableContactIds",contacts.stream().filter(Map.class::isInstance).map(c->((Map<?,?>)c).get("id"))
                .filter(cid->active&&(founder||assigned||editable.contains("field:contacts")||editable.contains("contact:"+cid))).toList());
        result.put("progress",visibleProgress(a,id,resources,ProgressFilter.ALL));
        result.put("pendingProgress",customers.pendingProgress(a,id));
        return result;
    }
    public Map<String,Object> external(Actor request,String external) {
        Actor a=actors.fresh(request);
        if(!CustomerSharing.canReadAll(a))throw ApiError.forbidden();
        return customers.byExternal(a,external);
    }
    private List<Map<String,Object>> visibleProgress(Actor a,String id,Set<String> resources,ProgressFilter filter) {
        boolean all=CustomerSharing.canReadAll(a)||resources.contains("collection:progress");
        boolean own=sharing.assigned(a,id);
        return customers.progress(a,id,filter).stream().filter(r->all||own&&a.id().equals(r.get("actorId"))||resources.contains("progress:"+r.get("id"))).map(r->withFiles(a,r)).toList();
    }
    private Map<String,Object> withFiles(Actor a,Map<String,Object> progress) {
        var result=new LinkedHashMap<>(progress);
        result.put("attachments",files.list(a,Db.str(progress,"id")));
        return result;
    }
    public List<Map<String,Object>> progress(Actor request,String id,ProgressFilter filter) {
        Actor a=actors.fresh(request);return visibleProgress(a,id,access(a,id),filter);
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
        var current=sharing.lock(a,id);requireOpen(current);
        if(version!=((Number)current.get("version")).intValue()) throw ApiError.conflict();
        // 撤权无需接收人仍在职，允许清理已停用账号的旧授权。
        if(!resources.isEmpty()) sharing.recipient(a,user);
        validateResources(a,id,resources,false);
        sharing.replace(a,id,user,resources);sharing.bump(a,id,version);
        customers.audit(a,"CUSTOMER_GRANTS_CHANGED",id,null,Map.of("recipientId",user,"resources",resources),"");
        events.publishEvent(new CustomerRoutingChanged(a,id));
        return Map.of("version",version+1,"recipientId",user,"resources",resources);
    }
    private void validateResources(Actor a,String id,Set<String> resources,boolean collections){
        var valid=new HashSet<String>();
        if(collections)valid.addAll(Set.of("collection:entries","collection:progress","collection:memberSummary","collection:memberHistory","collection:tasks"));
        CustomerSharing.FIELDS.forEach(f->valid.add("field:"+f));
        if(customers.get(a,id).get("contacts") instanceof List<?> contacts) for(Object c:contacts)
            if(c instanceof Map<?,?> contact)valid.add("contact:"+contact.get("id"));
        sharing.entries(a,id).forEach(r->valid.add("entry:"+r.get("id")));
        customers.progress(a,id).forEach(r->valid.add("progress:"+r.get("id")));
        if(!valid.containsAll(resources)) throw ApiError.bad("INVALID_RESOURCES","条目不存在或不属于当前客户");
    }
    public List<Map<String,Object>> windows(Actor request,String id){
        Actor a=actors.fresh(request);CustomerSharing.requireFounder(a);customers.get(a,id);
        return sharing.windows(a,id);
    }
    @Transactional public Map<String,Object> share(Actor request,String id,Map<String,Object> body,String key){
        Actor a=actors.fresh(request);CustomerSharing.requireFounder(a);
        Db.fields(body,"version","recipientId","resources","startsAt","endsAt","reason","delegable","includeFuture");
        if(Boolean.TRUE.equals(body.get("delegable")))throw ApiError.bad("DELEGATION_DISABLED","已停用委派读取权限");
        if(body.containsKey("includeFuture")&&!(body.get("includeFuture") instanceof Boolean))
            throw ApiError.bad("INVALID_SHARE","是否允许查看后续更新必须为布尔值");
        boolean includeFuture=Boolean.TRUE.equals(body.get("includeFuture"));
        int version=Db.version(body);String recipient=Db.required(body,"recipientId"),reason=Db.required(body,"reason");
        var resources=CustomerSharing.resources(body.get("resources"));
        if(resources.isEmpty()||reason.length()>500||body.containsKey("delegable")&&!(body.get("delegable") instanceof Boolean))
            throw ApiError.bad("INVALID_SHARE","共享范围、原因或可委派标记无效");
        var start=instant(body,"startsAt");var end=body.get("endsAt")==null?null:instant(body,"endsAt");
        if(end!=null&&(!end.isAfter(start)||!sharing.future(end)))throw ApiError.bad("INVALID_SHARE_PERIOD","结束时间必须晚于开始时间");
        var current=sharing.lock(a,id);requireOpen(current);
        return keys.execute(a,"CRM_SHARE",key,Map.of("customerId",id,"body",body),()->{
            if(!Objects.equals(version,current.get("version")))throw ApiError.conflict();
            sharing.recipient(a,recipient);validateResources(a,id,resources,true);
            String grant=Db.id();
            sharing.insertWindow(a,id,recipient,grant,start,end,resources,false,reason,includeFuture);
            sharing.bump(a,id,version);customers.audit(a,"CUSTOMER_SHARED",id,null,body,reason);
            events.publishEvent(new CustomerRoutingChanged(a,id));
            return Map.of("id",grant,"version",version+1,"includeFuture",includeFuture);
        });
    }
    static java.time.OffsetDateTime instant(Map<String,Object> body,String key){
        try{return java.time.OffsetDateTime.parse(Db.required(body,key));}
        catch(java.time.DateTimeException e){throw ApiError.bad("INVALID_SHARE_PERIOD","时间必须含时区");}
    }
    @Transactional
    public Map<String,Object> addProgress(Actor request,String id,Map<String,Object> body,String key) {
        Actor a=actors.fresh(request);
        var customer=sharing.lock(a,id);var visible=access(a,id);
        requireOpen(customer);
        if(!CustomerFollowupRevision.allowed(sharing,a,id))throw ApiError.forbidden();
        var attachmentIds=CustomerSharing.attachments(body.get("attachmentIds"));
        if(key==null||!key.matches("[A-Za-z0-9:_.-]{1,128}")) throw ApiError.bad("INVALID_IDEMPOTENCY_KEY","跟进需要有效的Idempotency-Key");
        var receipt=keys.execute(a,"CUSTOMER_PROGRESS_ADD",key,Map.of("customerId",id,"body",body),()->{
            var input=FollowupInput.parse(body,java.time.Instant.now());
            var next=input.next();String type=input.method(),stage=input.stage(),note=input.note();
            String period=input.details().get("banquetPeriodId");
            if(period!=null){
                if(CustomerSharing.founder(a))throw ApiError.bad("EMPLOYEE_REPORT_REQUIRED","宴请须由对接员工报告");
                var active=sharing.period(a,id);
                if(active==null||!period.equals(active.get("id"))||Boolean.TRUE.equals(active.get("banquetUsed")))
                    throw new ApiError(409,"BANQUET_UNAVAILABLE","本期宴请不存在、已过期或已使用");
            }
            if(!CustomerSharing.founder(a)){
                String name=CustomerSharing.canReadAll(a)||visible.contains("field:name")?Db.str(customers.get(a,id),"name"):"已授权客户";
                var before=Map.of("customerId",id,"customerName",name);
                var candidate=new LinkedHashMap<String,Object>(before);
                candidate.put("details",input.details());candidate.put("title","客户跟进审核 · "+name);candidate.put("stage",stage);candidate.put("note",note);
                candidate.put("followUpType",type);candidate.put("nextFollowUpAt",next==null?null:next.toString());
                candidate.put("attachmentIds",attachmentIds);candidate.put("attachments",files.lockPrivate(a,attachmentIds));
                var review=reviews.create(a,"CUSTOMER_FOLLOWUP",id,0,before,candidate,"提交客户跟进记录");
                files.reserve(a,Db.str(review,"id"),attachmentIds);
                var result=new LinkedHashMap<String,Object>();
                result.put("reviewId",review.get("id"));result.put("status","PENDING_REVIEW");result.put("customerId",id);
                result.put("reviewerId",review.get("reviewer_id"));result.put("reviewerName",review.get("reviewer_name"));
                result.put("reviewerConfigured",review.get("reviewer_configured"));
                return result;
            }
            var saved=customers.addProgress(a,id,stage,note,type,next,null,null);
            sharing.publishDetails(a,id,Db.str(saved,"id"),null,input.details());
            files.bind(a,Db.str(saved,"id"),attachmentIds);
            String progressId=Db.str(saved,"id");
            customers.audit(a,"CUSTOMER_PROGRESS_ADDED",progressId,null,customers.progressEntry(a,id,progressId),"");
            return Map.of("id",Db.str(saved,"id"));
        });
        if(receipt.containsKey("reviewId"))return receipt;
        var result=withFiles(a,customers.progressEntry(a,id,Db.str(receipt,"id")));
        result.put("status","APPROVED");return result;
    }
    static void requireOpen(Map<String,Object> customer) {
        if("ARCHIVED".equals(customer.get("status"))) throw new ApiError(409,"CUSTOMER_ARCHIVED","客户已归档");
    }
}
