package cn.workpanel.module.delivery.application;

import cn.workpanel.core.*;
import cn.workpanel.module.delivery.domain.DeliveryPolicy;
import cn.workpanel.module.delivery.infrastructure.ActivityParticipationRepository;
import cn.workpanel.shared.application.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class ActivityParticipationService {
    private final CurrentActors actors;
    private final CommandKeys keys;
    private final ActivityParticipationRepository repo;
    public ActivityParticipationService(CurrentActors actors,CommandKeys keys,ActivityParticipationRepository repo){
        this.actors=actors;this.keys=keys;this.repo=repo;
    }

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Map<String,Object> list(Actor identity,String id,String group,String search,int offset,int limit){
        var a=actors.fresh(identity);
        DeliveryPolicy.requireCompanyReader(a);
        if(group.equals("unlinked")&&!a.admin())throw ApiError.forbidden();
        Business.page(offset,limit);
        if(search.length()>128)throw ApiError.bad("INVALID_FILTER","关键词最多128字");
        var activity=repo.activity(a,id,false);
        return repo.page(a,id,Db.str(activity,"kind"),group,search.strip(),offset,limit);
    }

    @Transactional
    public Map<String,Object> link(Actor identity,String id,Map<String,Object> body,String key){
        var a=actors.locked(identity);
        DeliveryPolicy.requireCompanyReader(a);
        if(!a.admin())throw ApiError.forbidden();
        Db.fields(body,"records","version","reason");
        int version=Db.version(body);
        String reason=DeliveryPolicy.text(body,"reason",500);
        if(!(body.get("records") instanceof Map<?,?> inputs)||inputs.isEmpty()||inputs.size()>50)
            throw ApiError.bad("INVALID_RECORDS","请选择1至50条参与记录");
        var records=new TreeMap<String,Integer>();
        inputs.forEach((k,v)->{
            if(!(k instanceof String record)||record.isBlank()||record.length()>128||!(v instanceof Integer n)||n<1)
                throw ApiError.bad("INVALID_RECORDS","参与记录或版本无效");
            records.put(record,n);
        });
        return keys.execute(a,"ACTIVITY_PARTICIPATION_LINK",key,List.of(id,body),()->{
            var activity=repo.activity(a,id,true);
            if(!activity.get("version").equals(version)||!"ACTIVE".equals(activity.get("status")))throw ApiError.conflict();
            // Use stable row lock order for overlapping batches and keep all links in one transaction.
            records.forEach((record,v)->repo.attach(a,id,Db.str(activity,"kind"),record,v,reason));
            return Map.of("activityId",id,"linked",records.size());
        });
    }
}
