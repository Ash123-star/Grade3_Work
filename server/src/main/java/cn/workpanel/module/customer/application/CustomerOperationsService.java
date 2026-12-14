package cn.workpanel.module.customer.application;

import cn.workpanel.core.*;
import cn.workpanel.module.customer.domain.CustomerOperations.*;
import cn.workpanel.module.customer.domain.CustomerRepository;
import cn.workpanel.module.customer.infrastructure.CustomerOperationsRepository;
import cn.workpanel.shared.application.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.util.*;

@Service
@Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
public class CustomerOperationsService {
    private final CurrentActors actors;
    private final CustomerRepository customers;
    private final CustomerOperationsRepository operations;
    private final CommandKeys keys;
    private final DesignatedAdministrator administrators;

    public CustomerOperationsService(CurrentActors actors,CustomerRepository customers,
                                     CustomerOperationsRepository operations,CommandKeys keys,DesignatedAdministrator administrators) {
        this.actors=actors;
        this.customers=customers;
        this.operations=operations;
        this.keys=keys;
        this.administrators=administrators;
    }

    private Actor admin(Actor request, boolean write) {
        Actor a=write?actors.locked(request):actors.fresh(request);
        a.requireAdmin();
        if(!administrators.allows(a.company(),a.id()))throw ApiError.forbidden();
        return a;
    }

    public Map<String,Object> overview(Actor request) {
        return operations.overview(admin(request,false));
    }
    public Map<String,Object> options(Actor request) {
        return operations.handoffOptions(admin(request,false));
    }
    public Map<String,Object> list(Actor request,Filter filter,String owner,String search,boolean handled,int offset,int limit) {
        var a=admin(request,false);
        boolean hasOwner=!owner.isBlank();
        if(filter==null||offset<0||limit<1||limit>100||search.length()>100||owner.length()>256||
                search.indexOf(0)>=0||owner.indexOf(0)>=0||(filter==Filter.OWNER)!=hasOwner||
                handled&&!filter.reminder())
            throw ApiError.bad("INVALID_FILTER","筛选或分页参数错误");
        return operations.list(a,filter,owner,search.strip(),handled,offset,limit,null);
    }

    @Transactional
    public Map<String,Object> reminder(Actor request,Reminder r,String key) {
        Actor a=admin(request,true);
        r.validate();
        return keys.execute(a,"CUSTOMER_REMINDER",key,r,()->{
            customers.lock(a,r.id());
            var list=operations.list(a,r.category(),"","",!r.handled(),0,1,r.id());
            var items=(List<?>)list.get("items");
            if(items.isEmpty()||!(items.getFirst() instanceof Map<?,?> row)||
                !r.occurrence().equals(row.get("occurrence"))||!r.version().equals(row.get("revision")))
                throw ApiError.conflict();
            operations.setReminder(a,r);
            customers.audit(a,"CUSTOMER_REMINDER",r.id(),!r.handled(),r,"");
            return Map.of("handled",r.handled(),"version",r.version()+1);
        });
    }

    @Transactional
    public Map<String,Object> handoff(Actor request,Handoff h,String key) {
        admin(request,false);
        h.validate();
        customers.lockProfileWrites(request);
        Actor a=admin(request,true);
        return keys.execute(a,"CUSTOMER_HANDOFF",key,h,()->{
            operations.requireRecipient(a,h.recipient());
            for(var c:h.customers().stream().sorted(Comparator.comparing(Selection::id)).toList()){
                customers.lock(a,c.id());
                operations.replace(a,c,h.source(),h.recipient());
            }
            String batch=Db.id();
            customers.audit(a,"CUSTOMER_HANDOFF",batch,Map.of("source",h.source()),h,h.reason().strip());
            return Map.of("id",batch,"amount",h.customers().size());
        });
    }
}
