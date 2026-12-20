package cn.workpanel.module.customer.application;

import cn.workpanel.core.*;
import cn.workpanel.module.customer.infrastructure.CustomerOperationsRepository;
import cn.workpanel.shared.application.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.util.*;

@Service
@Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
public class CustomerOperationsService {
    private final CurrentActors actors;
    private final CustomerOperationsRepository operations;
    private final DesignatedAdministrator administrators;

    public CustomerOperationsService(CurrentActors actors,
                                     CustomerOperationsRepository operations,DesignatedAdministrator administrators) {
        this.actors=actors;
        this.operations=operations;
        this.administrators=administrators;
    }

    private Actor admin(Actor request) {
        Actor a=actors.fresh(request);
        a.requireAdmin();
        if(!administrators.allows(a.company(),a.id()))throw ApiError.forbidden();
        return a;
    }

    public Map<String,Object> overview(Actor request) {
        return operations.overview(admin(request));
    }
    public Map<String,Object> periods(Actor request,String customer,int offset,int limit){
        var a=admin(request);
        Business.page(offset,limit);
        return operations.periods(a,customer,offset,limit);
    }
    public Map<String,Object> members(Actor request,String search,int offset,int limit){
        var a=admin(request);
        Business.page(offset,limit);
        if(search.length()>100||search.indexOf(0)>=0)throw ApiError.bad("INVALID_FILTER","搜索内容无效");
        return operations.members(a,search.strip(),offset,limit);
    }
    public Map<String,Object> redemptions(Actor request,String customer,int offset,int limit){
        var a=admin(request);
        Business.page(offset,limit);
        return operations.redemptions(a,customer,offset,limit);
    }
}
