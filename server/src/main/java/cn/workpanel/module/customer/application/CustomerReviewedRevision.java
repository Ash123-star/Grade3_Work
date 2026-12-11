package cn.workpanel.module.customer.application;

import cn.workpanel.core.*;
import cn.workpanel.module.customer.domain.*;
import cn.workpanel.module.customer.infrastructure.*;
import cn.workpanel.module.review.api.*;
import cn.workpanel.shared.api.ActorContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.util.*;

@Service
public class CustomerReviewedRevision implements ReviewedRevisionApplication {
    public record Revision(Map<String,Object> before,Map<String,Object> after,Map<String,Object> original,int customerVersion){}
    private final CustomerRepository customers;
    private final CustomerSharingRepository sharing;
    private final CustomerRevisionRepository revisions;
    private final cn.workpanel.module.delivery.infrastructure.DeliveryRepository deliveries;
    public CustomerReviewedRevision(CustomerRepository customers,CustomerSharingRepository sharing,CustomerRevisionRepository revisions,cn.workpanel.module.delivery.infrastructure.DeliveryRepository deliveries){
        this.customers=customers;this.sharing=sharing;this.revisions=revisions;
        this.deliveries=deliveries;
    }
    @Override public Set<String> kinds(){return Set.of("CUSTOMER_UPDATE","CUSTOMER_ENTRY_UPDATE");}

    Revision prepare(Actor applicant,String id,int version,Map<String,Object> command){
        String type=Db.required(command,"changeType");
        if(type.equals("PARTICIPATION_UPDATE"))return participation(applicant,id,version,command);
        if(!Set.of("PROFILE","ENTRY_UPDATE","ENTRY_CREATE").contains(type))throw ApiError.bad("INVALID_CHANGE","无效的修改类型");
        Set<String> grants=sharing.editable(applicant,id);
        if(grants.isEmpty())throw forbiddenField();
        var profile=customers.get(applicant,id);
        if(!"ACTIVE".equals(profile.get("status")))throw new ApiError(409,"CUSTOMER_ARCHIVED","客户已归档");
        int customerVersion=(int)profile.get("version");
        if(!(command.get("changes") instanceof Map<?,?> raw)||raw.isEmpty())throw ApiError.bad("INVALID_CHANGE","请填写拟修改的字段");
        var changes=new LinkedHashMap<String,Object>();raw.forEach((k,v)->changes.put(k.toString(),v));
        Map<String,Object> original=profile;
        var envelope=new LinkedHashMap<String,Object>();envelope.put("customerId",id);envelope.put("changeType",type);
        if(type.equals("ENTRY_UPDATE")){
            String entryId=Db.required(command,"entryId");
            if(!grants.contains("entry:"+entryId)&&!grants.contains("collection:entries"))throw forbiddenField();
            original=revisions.entry(applicant,id,entryId);envelope.put("entryId",entryId);
        }else if(command.get("entryId")!=null)throw ApiError.bad("INVALID_CHANGE","此变更不接受条目编号");
        if(!Objects.equals(version,original.get("version")))throw ApiError.conflict();
        List<Map<String,Object>> touched=null;
        if(type.equals("PROFILE")){
            if(changes.containsKey("contacts")){
                boolean whole=grants.contains("field:contacts");
                // The stored scope fixes the meaning of a pending change even if a grant changes.
                if(command.get("reviewResources") instanceof List<?> scope){
                    if(scope.contains("field:contacts")&&!whole)throw forbiddenField();
                    if(!scope.contains("field:contacts"))touched=authorizedContacts(profile,changes,grants);
                }else if(!whole)touched=authorizedContacts(profile,changes,grants);
            }
            for(String key:changes.keySet())if(!(CustomerProfileFields.COLUMNS.containsKey(key)||Set.of("name","phone","email","note","contacts").contains(key))||
                !(grants.contains("field:"+key)||("contacts".equals(key)&&touched!=null)))throw forbiddenField();
            var input=new HashMap<>(changes);input.put("kind",profile.get("kind"));input.put("version",version);if(!input.containsKey("name"))input.put("name",profile.get("name"));
            if(touched!=null&&changes.containsKey("contacts"))input.put("contacts",mergedContacts(profile,changes));
            var draft=CustomerDraft.parse(input,true);
            changes.replaceAll((k,v)->switch(k){case "name"->draft.name();case "email"->draft.email();case "phone"->draft.phone();case "note"->draft.note();case "contacts"->{
                var existing=new HashSet<String>();
                for(Object row:(List<?>)profile.get("contacts"))if(row instanceof Map<?,?> c)existing.add(c.get("id").toString());
                for(var c:draft.contacts())if(!c.id().isEmpty()&&!existing.contains(c.id()))throw ApiError.bad("INVALID_CONTACTS","联系人不属于本客户");
                yield v;
            }default->draft.profile().get(k);});
        }else{
            if(type.equals("ENTRY_CREATE")&&!grants.contains("collection:entries")&&!sharing.legacyAccess(applicant,id))throw forbiddenField();
            Db.fields(changes,"title","content");
            if(type.equals("ENTRY_CREATE")){original=Map.of();Db.required(changes,"title");Db.required(changes,"content");}
            changes.replaceAll((k,v)->{String text=Db.required(changes,k);if(text.length()>(k.equals("title")?100:4000))throw ApiError.bad("INVALID_ENTRY","条目过长");return text;});
        }
        var old=new LinkedHashMap<String,Object>();var prior=original;
        changes.entrySet().removeIf(e->Objects.equals(e.getValue(),prior.get(e.getKey())));
        if(changes.isEmpty())throw ApiError.bad("UNCHANGED","没有实际修改");
        for(String k:changes.keySet())old.put(k,k.equals("contacts")&&touched!=null?touched:prior.get(k));
        var before=new LinkedHashMap<>(envelope);before.put("changes",old);
        before.put("customerVisibleName",grants.contains("field:name")?profile.get("name"):"客户 #"+id);
        envelope.put("changes",changes);
        var scope=new TreeSet<String>();
        if(type.equals("ENTRY_UPDATE"))scope.add("entry:"+envelope.get("entryId"));
        if(type.equals("ENTRY_CREATE")&&grants.contains("collection:entries"))scope.add("collection:entries");
        if(type.equals("PROFILE"))for(String field:changes.keySet()){
            if(field.equals("contacts")&&touched!=null)for(var contact:touched)scope.add("contact:"+contact.get("id"));
            else scope.add("field:"+field);
        }
        // Creating a new entry is not implied by a grant on some unrelated existing entry.
        envelope.put("reviewResources",List.copyOf(scope));
        return new Revision(before,envelope,original,customerVersion);
    }
    static ApiError forbiddenField(){return new ApiError(403,"UNAUTHORIZED_CUSTOMER_FIELD","只能修改已授权字段或条目");}

    private Revision participation(Actor applicant,String customer,int version,Map<String,Object> command) {
        var resources=sharing.editable(applicant,customer).stream().filter(CustomerSharing::allowsFollowup).sorted().toList();
        if(resources.isEmpty())throw forbiddenField();
        if(command.get("reviewResources") instanceof List<?> required && !resources.containsAll(required))throw forbiddenField();
        var profile=customers.get(applicant,customer);
        if(!"ACTIVE".equals(profile.get("status")))throw new ApiError(409,"CUSTOMER_ARCHIVED","客户已归档");
        String delivery=Db.required(command,"deliveryId");
        var current=deliveries.get(applicant,delivery,true);
        if(!customer.equals(current.get("customerId")))throw ApiError.notFound();
        if(!applicant.id().equals(current.get("ownerId"))&&!((List<?>)current.get("participants")).contains(applicant.id()))throw ApiError.forbidden();
        if(!Objects.equals(version,current.get("version")))throw ApiError.conflict();
        if(!(command.get("changes") instanceof Map<?,?> raw)||raw.isEmpty())throw ApiError.bad("INVALID_CHANGE","请填写拟修改的参与内容");
        var changes=new LinkedHashMap<String,Object>();raw.forEach((k,v)->changes.put(k.toString(),v));
        Db.fields(changes,"kind","title","businessDate","ownerId","participants","location","outcome");
        var merged=new HashMap<>(current);merged.putAll(changes);
        var draft=cn.workpanel.module.delivery.domain.DeliveryPolicy.draft(merged);
        cn.workpanel.module.delivery.domain.DeliveryPolicy.validateEdit(draft,current);
        deliveries.validateEmployees(applicant,draft);
        changes.replaceAll((key,value)->draft.snapshot().get(key));
        changes.entrySet().removeIf(e->Objects.equals(e.getValue(),current.get(e.getKey())));
        var beforeChanges=new LinkedHashMap<String,Object>();changes.keySet().forEach(k->beforeChanges.put(k,current.get(k)));
        var after=new LinkedHashMap<String,Object>();after.put("customerId",customer);after.put("deliveryId",delivery);
        after.put("changeType","PARTICIPATION_UPDATE");after.put("changes",changes);after.put("reviewResources",resources);
        var before=new LinkedHashMap<>(after);before.put("changes",beforeChanges);
        return new Revision(before,after,current,((Number)profile.get("version")).intValue());
    }
    /** A contact-specific grant permits patching identified contacts, never replacing the collection. */
    private static List<Map<String,Object>> authorizedContacts(Map<String,Object> profile,Map<String,Object> changes,Set<String> grants){
        if(!(changes.get("contacts") instanceof List<?> patches)||patches.isEmpty()||patches.size()>30)throw forbiddenField();
        var previous=new ArrayList<Map<String,Object>>();var next=new ArrayList<Map<String,Object>>();
        var seen=new HashSet<String>();
        for(Object value:patches){
            if(!(value instanceof Map<?,?> patch)||!(patch.get("id") instanceof String id)||
                !(grants.contains("contact:"+id)||grants.contains("field:contacts"))||!seen.add(id))throw forbiddenField();
            var current=contacts(profile).stream().filter(c->id.equals(c.get("id"))).findFirst().orElseThrow(CustomerReviewedRevision::forbiddenField);
            var merged=new LinkedHashMap<>(current);patch.forEach((k,v)->merged.put(k.toString(),v));
            if(!current.equals(merged)){previous.add(current);next.add(merged);}
        }
        if(next.isEmpty())changes.remove("contacts");else changes.put("contacts",next);
        return previous;
    }
    @SuppressWarnings("unchecked")
    private static List<Map<String,Object>> contacts(Map<String,Object> profile){
        return (List<Map<String,Object>>)profile.get("contacts");
    }
    private static List<Map<String,Object>> mergedContacts(Map<String,Object> original,Map<String,Object> patch){
        var replacements=new HashMap<Object,Map<String,Object>>();
        for(var c:contacts(patch))replacements.put(c.get("id"),c);
        return contacts(original).stream().map(c->replacements.getOrDefault(c.get("id"),c)).toList();
    }
    @Override @Transactional(propagation=Propagation.MANDATORY)
    public void apply(String kind,ActorContext applicantContext,ActorContext approverContext,String id,int version,Map<String,Object> candidate,String reason){
        Actor applicant=ReviewActors.actor(applicantContext),approver=ReviewActors.actor(approverContext);
        if(!applicant.company().equals(approver.company())||applicant.id().equals(approver.id())||CustomerSharing.founder(applicant))throw ApiError.forbidden();
        customers.lockProfileWrites(applicant);sharing.lock(applicant,id);
        if(candidate.get("changes") instanceof Map<?,?> fields && fields.containsKey("contacts") && !candidate.containsKey("reviewResources"))
            throw new ApiError(409,"CONTACT_SCOPE_UNKNOWN","旧申请未记录联系人范围，请撤回后重新提交");
        var revision=prepare(applicant,id,version,candidate);
        @SuppressWarnings("unchecked") var changes=(Map<String,Object>)revision.after().get("changes");
        String type=Db.str(candidate,"changeType");
        if(type.equals("PARTICIPATION_UPDATE")){
            var merged=new HashMap<>(revision.original());merged.putAll(changes);
            deliveries.edit(applicant,Db.str(candidate,"deliveryId"),version,cn.workpanel.module.delivery.domain.DeliveryPolicy.draft(merged));
            sharing.bump(approver,id,revision.customerVersion());
        }else if(type.equals("PROFILE")){
            if(changes.get("contacts") instanceof List<?>){
                if(candidate.get("reviewResources") instanceof List<?> resources && !resources.contains("field:contacts")){
                    changes.put("contacts",mergedContacts(revision.original(),changes));
                }
                var input=new HashMap<>(changes);input.put("kind",revision.original().get("kind"));input.putIfAbsent("name",revision.original().get("name"));input.put("version",version);
                changes.put("contacts",CustomerDraft.parse(input,true).contacts().stream().map(c->c.id().isEmpty()?c.withId("con_"+Db.id()):c).toList());
            }
            revisions.applyProfile(approver,id,version,changes);
        }else{
            boolean create=type.equals("ENTRY_CREATE");String entry=create?"ent_"+Db.id():Db.str(candidate,"entryId");
            sharing.save(applicant,id,entry,(String)changes.getOrDefault("title",revision.original().get("title")),(String)changes.getOrDefault("content",revision.original().get("content")),create?0:version);
            sharing.bump(approver,id,revision.customerVersion());
            if(create&&sharing.legacyAccess(applicant,id)&&!sharing.editable(applicant,id).contains("collection:entries"))
                revisions.grantNewEntry(approver,id,applicant.id(),entry);
        }
    }
}
