package cn.workpanel.module.customer.application;
import cn.workpanel.core.*;
import cn.workpanel.module.memory.application.*;
import cn.workpanel.module.memory.infrastructure.*;

import cn.workpanel.*;
import cn.workpanel.module.customer.api.CustomerProgressFileAccess;
import cn.workpanel.module.customer.domain.CustomerSharing;
import cn.workpanel.module.customer.infrastructure.CustomerProgressAttachmentRepository;
import cn.workpanel.module.customer.infrastructure.CustomerSharingRepository;
import cn.workpanel.shared.application.CurrentActors;
import org.springframework.stereotype.Service;

@Service
public class CustomerProgressAttachmentAccess implements CustomerProgressFileAccess {
    private final CustomerProgressAttachmentRepository files;
    private final CustomerSharingRepository sharing;
    private final CurrentActors actors;
    public CustomerProgressAttachmentAccess(CustomerProgressAttachmentRepository files,CustomerSharingRepository sharing,CurrentActors actors) {
        this.files=files;this.sharing=sharing;this.actors=actors;
    }
    public boolean bound(String company,String id) { return files.bound(company,id); }
    public void requireRead(Actor request,String attachment) {
        Actor a=actors.fresh(request);
        if(files.pending(a.company(),attachment)){
            if(!CustomerSharing.canReadAll(a)&&!files.mayReadPending(a,attachment))throw ApiError.notFound();
            return;
        }
        if(files.participationBound(a.company(),attachment))throw ApiError.notFound();
        var progress=files.progress(a,attachment);
        if(CustomerSharing.canReadAll(a)) return;
        String customerId=Db.str(progress,"customer_id");
        var grants=sharing.readable(a,customerId);
        if(grants.isEmpty())throw ApiError.notFound();
        if(!grants.contains("collection:progress")&&!grants.contains("progress:"+progress.get("id"))
                &&!(a.id().equals(progress.get("actor_id"))&&sharing.assigned(a,customerId)))
            throw ApiError.notFound();
    }
}
