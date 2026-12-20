package cn.workpanel.module.customer.application;

import cn.workpanel.core.ApiError;
import cn.workpanel.core.Db;
import cn.workpanel.module.customer.domain.CustomerSharing;
import cn.workpanel.module.customer.infrastructure.CustomerSharingRepository;
import cn.workpanel.module.review.api.ReviewActors;
import cn.workpanel.module.review.api.ReviewedRevisionApplication;
import cn.workpanel.shared.api.ActorContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.Set;

@Service
public class CustomerAccessRevision implements ReviewedRevisionApplication {
    private final CustomerSharingRepository sharing;
    public CustomerAccessRevision(CustomerSharingRepository sharing){this.sharing=sharing;}

    @Override public Set<String> kinds(){return Set.of("CUSTOMER_ACCESS");}

    @Override @Transactional(propagation=Propagation.MANDATORY)
    public void apply(String kind,ActorContext applicantContext,ActorContext approverContext,String customerId,
                      int version,Map<String,Object> candidate,String reason){
        var applicant=ReviewActors.actor(applicantContext);
        var approver=ReviewActors.actor(approverContext);
        if(!applicant.company().equals(approver.company())||applicant.id().equals(approver.id())
                ||!"ACTIVE".equals(applicant.status())||applicant.mustChange())throw ApiError.forbidden();
        var customer=sharing.lock(applicant,customerId);
        if(!"ACTIVE".equals(customer.get("status"))||!Integer.valueOf(version).equals(customer.get("version")))throw ApiError.conflict();
        if(!sharing.assigned(applicant,customerId))throw ApiError.notFound();
        var resources=CustomerSharing.requestable(candidate.get("reviewResources"));
        var end=candidate.get("endsAt")==null?null:CustomerSharingService.instant(candidate,"endsAt");
        sharing.approveAccess(approver,customerId,applicant.id(),Db.required(candidate,"sourceRequest"),reason,resources,end);
        sharing.bump(approver,customerId,version);
    }
}
