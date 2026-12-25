package cn.workpanel.module.customer.application;
import cn.workpanel.core.*;
import cn.workpanel.module.memory.application.*;
import cn.workpanel.module.memory.infrastructure.*;

import cn.workpanel.*;
import cn.workpanel.module.customer.domain.*;
import cn.workpanel.shared.application.CommandKeys;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

/** 客户主数据由创始人维护，读取由条目权限服务过滤。 */
@Service
public class CustomerService {
    private final CustomerRepository repo;
    private final CommandKeys keys;
    private final CustomerSharingService sharing;
    public CustomerService(CustomerRepository repo,CommandKeys keys,CustomerSharingService sharing) { this.repo=repo;this.keys=keys;this.sharing=sharing; }
    private Actor admin(Actor request) {
        Actor a=repo.current(request);
        if(!a.admin()&&!CustomerSharing.founder(a)) throw ApiError.forbidden();
        if(!a.status().equals("ACTIVE")) throw ApiError.forbidden();
        if(a.mustChange()) throw new ApiError(403,"PASSWORD_CHANGE_REQUIRED","首次登录请修改密码");
        return a;
    }
    private Actor founder(Actor request) {
        Actor a=admin(request);CustomerSharing.requireFounder(a);return a;
    }
    private static String search(String value) {
        String s=value==null?"":value.trim();
        if(s.length()>100) throw ApiError.bad("INVALID_SEARCH","关键词最多100字");
        return s;
    }
    public Map<String,Object> list(Actor request,String search,String kind,int cursor,int limit) {
        return list(request,search,kind,Map.of(),cursor,limit);
    }
    public Map<String,Object> list(Actor request,String search,String kind,Map<String,String> filters,int cursor,int limit) {
        Business.page(cursor,limit);
        String k=kind==null?"":kind.trim().toUpperCase(Locale.ROOT);
        if(!k.isEmpty()&&!k.equals("INDIVIDUAL")&&!k.equals("ENTERPRISE")) throw ApiError.bad("INVALID_KIND","客户类型无效");
        return sharing.list(request,search(search),k,filters,cursor,limit);
    }
    @Transactional public Map<String,Object> create(Actor request,Map<String,Object> body,String key) {
        Actor a=founder(request);var draft=CustomerDraft.parse(body,false);
        if(body.containsKey("confirmDuplicate")&&(!(body.get("confirmDuplicate") instanceof Boolean)||key==null))
            throw ApiError.bad("INVALID_DUPLICATE_CONFIRMATION","确认重复建档须提交有效请求标识");
        if(key==null) return persistCustomer(a,draft,true,false);
        validateKey(key);
        var receipt=keys.execute(a,"CUSTOMER_CREATE",key,body,()->Map.of(
            "id",Db.str(persistCustomer(a,draft,true,Boolean.TRUE.equals(body.get("confirmDuplicate"))),"id")));
        return repo.get(a,Db.str(receipt,"id"));
    }
    private Map<String,Object> persistCustomer(Actor a,CustomerDraft draft,boolean checkDuplicate,boolean confirmed) {
        repo.lockProfileWrites(a);
        if(checkDuplicate&&!confirmed&&repo.hasSimilarActiveProfile(a,draft))
            throw new ApiError(409,"CUSTOMER_POSSIBLE_DUPLICATE","已有同名或联系方式相同的客户");
        if(draft.ownerProvided())throw ApiError.bad("INVALID_OWNER","请通过分享授权设置对接员工");
        try {
            var created=repo.create(a,draft,draft.contacts()==null?List.of():contactIds(draft.contacts(),Set.of()));
            repo.audit(a,"CUSTOMER_CREATED",Db.str(created,"id"),null,created,confirmed?"已确认疑似重复":"");
            return created;
        } catch(DuplicateKeyException e) { throw duplicateIdentifier(e); }
    }
    public Map<String,Object> detail(Actor request,String id) {
        return sharing.detail(request,id);
    }
    public Map<String,Object> byExternal(Actor request,String externalId) {
        String key=externalId==null?"":externalId.trim();
        if(key.isEmpty()||key.length()>200) throw ApiError.bad("INVALID_EXTERNAL_ID","商城外部ID无效");
        return sharing.external(request,key);
    }
    @Transactional public Map<String,Object> update(Actor request,String id,Map<String,Object> body) {
        Actor a=founder(request);
        repo.lockProfileWrites(a);
        CustomerSharingService.requireOpen(repo.lock(a,id));
        var before=repo.get(a,id);
        if ("ARCHIVED".equals(body.get("status")) && body.keySet().equals(Set.of("version","status"))) {
            int version=Db.version(body);
            if(!Objects.equals(before.get("version"),version))throw ApiError.conflict();
            if(!a.id().equals(before.get("createdBy")))throw ApiError.forbidden();
            var archived=repo.archive(a,id,version);
            repo.audit(a,"CUSTOMER_UPDATED",id,before,archived,"归档客户");
            return archived;
        }
        var draft=CustomerDraft.parse(body,true);
        if(!Objects.equals(before.get("version"),draft.version())) throw ApiError.conflict();
        if(!draft.status().equals(before.get("status")) && !a.id().equals(before.get("createdBy")))throw ApiError.forbidden();
        if(!draft.kind().equals(before.get("kind")))throw ApiError.bad("INVALID_KIND","建档后不可更改客户类型");
        if(draft.ownerProvided())throw ApiError.bad("INVALID_OWNER","请通过分享授权设置对接员工");
        var priorContacts=before.get("contacts") instanceof List<?> prior?prior:List.of();
        var contacts=draft.contacts();
        if(contacts==null&&draft.kind().equals("INDIVIDUAL")&&!priorContacts.isEmpty())
            throw ApiError.bad("INVALID_CONTACTS","变更为个人客户前须明确清空企业联系人");
        if(contacts!=null) {
            var ids=new HashSet<String>();
            for(Object prior:priorContacts) if(prior instanceof Map<?,?> row&&row.get("id") instanceof String contactId) ids.add(contactId);
            contacts=contactIds(contacts,ids);
        }
        try { var updated=repo.update(a,id,draft,contacts);repo.audit(a,"CUSTOMER_UPDATED",id,before,updated,"");return updated; }
        catch(DuplicateKeyException e) { throw duplicateIdentifier(e); }
    }
    private static ApiError duplicateIdentifier(DuplicateKeyException e){
        return e.getMostSpecificCause() instanceof org.postgresql.util.PSQLException pg&&pg.getServerErrorMessage()!=null&&
            "customers_active_credit_idx".equals(pg.getServerErrorMessage().getConstraint())?
            new ApiError(409,"CUSTOMER_CREDIT_CONFLICT","信用代码已被其他有效客户使用"):
            new ApiError(409,"CUSTOMER_EXTERNAL_CONFLICT","商城外部ID已被其他客户使用");
    }
    private static List<CustomerDraft.Contact> contactIds(List<CustomerDraft.Contact> contacts,Set<String> existing) {
        return contacts.stream().map(contact->{
            if(contact.id().isEmpty()) return contact.withId("con_"+Db.id());
            if(!existing.contains(contact.id())) throw ApiError.bad("INVALID_CONTACTS","联系人不属于当前客户");
            return contact;
        }).toList();
    }
    public List<Map<String,Object>> progress(Actor request,String id,String actor,String method,String from,String to) {
        return sharing.progress(request,id,ProgressFilter.parse(actor,method,from,to));
    }
    @Transactional public Map<String,Object> addProgress(Actor request,String id,Map<String,Object> body,String key) {
        return sharing.addProgress(request,id,body,key);
    }
    private static void validateKey(String key) {
        if(key==null||!key.matches("[A-Za-z0-9:_.-]{1,128}"))
            throw ApiError.bad("INVALID_IDEMPOTENCY_KEY","需要1–128位Idempotency-Key");
    }
}
