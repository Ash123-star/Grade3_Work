package cn.workpanel.module.customer.application;

import cn.workpanel.core.*;
import cn.workpanel.module.customer.domain.CustomerSharing;
import cn.workpanel.module.customer.infrastructure.*;
import cn.workpanel.module.review.application.ReviewApplicationService;
import cn.workpanel.module.review.domain.ReviewPolicy;
import cn.workpanel.shared.application.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

@Service
public class CustomerChangeReviewService{
    private final CurrentActors actors;private final CommandKeys keys;private final CustomerReviewedRevision revisions;
    private final CustomerSharingRepository sharing;private final CustomerRevisionRepository history;private final ReviewApplicationService reviews;
    public CustomerChangeReviewService(CurrentActors actors,CommandKeys keys,CustomerReviewedRevision revisions,CustomerSharingRepository sharing,CustomerRevisionRepository history,ReviewApplicationService reviews){
        this.actors=actors;this.keys=keys;this.revisions=revisions;this.sharing=sharing;this.history=history;this.reviews=reviews;
    }
    @Transactional
    public Map<String,Object> requestAccess(Actor request,String id,Map<String,Object> body,String key){
        Actor applicant=actors.fresh(request);
        if(applicant.admin())throw ApiError.forbidden();
        if(CustomerSharing.founder(applicant))throw ApiError.bad("ALREADY_AUTHORIZED","创始人无需申请客户读取权");
        Db.fields(body,"resources","endsAt","reason");
        var resources=CustomerSharing.requestable(body.get("resources"));
        String reason=Db.required(body,"reason");
        if(reason.length()>500)throw ApiError.bad("INVALID_FIELD","申请原因最多500字");
        var end=body.get("endsAt")==null?null:CustomerSharingService.instant(body,"endsAt");
        var customer=sharing.lock(applicant,id);
        if(!"ACTIVE".equals(customer.get("status"))||!sharing.assigned(applicant,id))throw ApiError.notFound();
        var visible=sharing.readable(applicant,id);
        if(resources.stream().anyMatch(visible::contains))
            throw ApiError.bad("ALREADY_AUTHORIZED","所选字段当前已可查看，无需重复申请");
        return keys.execute(applicant,"CUSTOMER_ACCESS_REQUEST",key,Map.of("customerId",id,"body",body),()->{
            if(end!=null&&!sharing.future(end))throw ApiError.bad("INVALID_SHARE_PERIOD","申请期限已结束");
            if(sharing.accessPending(applicant,id))throw new ApiError(409,"ACCESS_PENDING","已有待审读取申请");
            var candidate=new LinkedHashMap<String,Object>();
            candidate.put("reviewResources",List.copyOf(resources));
            candidate.put("endsAt",end==null?null:end.toString());
            int version=((Number)customer.get("version")).intValue();
            var review=reviews.create(applicant,"CUSTOMER_ACCESS",id,version,Map.of(),candidate,reason);
            return Map.of("reviewId",review.get("id"),"status",review.get("status"),"reviewerConfigured",review.get("reviewer_configured"));
        });
    }
    @Transactional public Map<String,Object> submit(Actor request,String id,Map<String,Object> body,String key){
        Actor a=actors.fresh(request);
        if(CustomerSharing.founder(a))throw ApiError.bad("DIRECT_UPDATE_REQUIRED","创始人请直接编辑客户");
        sharing.lock(a,id);if(!sharing.assigned(a,id)&&sharing.grants(a,id).isEmpty())throw ApiError.notFound();
        Db.fields(body,"changeType","entryId","expectedVersion","reason","changes");
        return keys.execute(a,"CUSTOMER_CHANGE_REQUEST",key,Map.of("customerId",id,"body",body),()->{
            int version=ReviewPolicy.expectedVersion(body);String reason=Db.required(body,"reason");
            var revision=revisions.prepare(a,id,version,body);
            if(history.pending(a,id))throw new ApiError(409,"CHANGE_PENDING","已有待审申请，请先撤回或等待决定");
            String kind="PROFILE".equals(body.get("changeType"))?"CUSTOMER_UPDATE":"CUSTOMER_ENTRY_UPDATE";
            var review=reviews.create(a,kind,id,version,revision.before(),revision.after(),reason);
            return Map.of("reviewId",review.get("id"),"customerId",id,"kind",kind,"status",review.get("status"),"expectedVersion",version,"reviewerConfigured",review.get("reviewer_configured"));
        });
    }
    @Transactional(readOnly=true) public List<Map<String,Object>> list(Actor request,String id){
        Actor a=actors.fresh(request);boolean founder=CustomerSharing.founder(a);
        if(!founder&&!sharing.assigned(a,id)&&sharing.grants(a,id).isEmpty())throw ApiError.notFound();
        return history.history(a,id,founder).stream().map(r->reviews.get(a,r)).toList();
    }
}
