package cn.workpanel.module.customer.application;

import cn.workpanel.core.*;
import cn.workpanel.module.customer.domain.*;
import cn.workpanel.module.customer.infrastructure.*;
import cn.workpanel.module.review.api.*;
import cn.workpanel.shared.api.ActorContext;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class CustomerFollowupRevision implements ReviewedRevisionApplication {
    private final CustomerRepository customers;
    private final CustomerSharingRepository sharing;
    private final CustomerProgressAttachmentRepository files;
    public CustomerFollowupRevision(CustomerRepository customers,CustomerSharingRepository sharing,CustomerProgressAttachmentRepository files){
        this.customers=customers;this.sharing=sharing;this.files=files;
    }
    public Set<String> kinds(){return Set.of("CUSTOMER_FOLLOWUP");}

    static boolean allowed(CustomerSharingRepository sharing,Actor a,String id){
        return CustomerSharing.founder(a)||sharing.assigned(a,id);
    }

    @Override @Transactional(propagation=Propagation.MANDATORY)
    public void apply(String kind,ActorContext applicant,ActorContext approver,String id,int version,Map<String,Object> candidate,String reason){
        Actor a=ReviewActors.actor(applicant);
        CustomerSharingService.requireOpen(sharing.lock(a,id));
        if(!allowed(sharing,a,id)||a.id().equals(approver.userId()))throw ApiError.forbidden();
        String review=Db.required(candidate,"sourceRequest");
        var next=candidate.get("nextFollowUpAt")==null?null:OffsetDateTime.parse(Db.str(candidate,"nextFollowUpAt"));
        var saved=customers.addProgress(a,id,Db.required(candidate,"stage"),Db.str(candidate,"note"),
            Db.required(candidate,"followUpType"),next,review,approver.userId());
        String progress=Db.str(saved,"id");
        var details=candidate.get("details") instanceof Map<?,?> map?map:Map.of();
        sharing.publishDetails(a,id,progress,review,details);
        files.transfer(a,review,progress,CustomerSharing.attachments(candidate.get("attachmentIds")));
        customers.audit(a,"CUSTOMER_PROGRESS_ADDED",progress,null,customers.progressEntry(a,id,progress),reason);
    }
}
