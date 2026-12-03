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
    @Transactional public Map<String,Object> submit(Actor request,String id,Map<String,Object> body,String key){
        Actor a=actors.fresh(request);
        if(CustomerSharing.founder(a))throw ApiError.bad("DIRECT_UPDATE_REQUIRED","创始人请直接编辑客户");
        sharing.lock(a,id);if(sharing.grants(a,id).isEmpty())throw ApiError.notFound();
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
        if(!founder&&sharing.grants(a,id).isEmpty())throw ApiError.notFound();
        return history.history(a,id,founder).stream().map(r->reviews.get(a,r)).toList();
    }
}
