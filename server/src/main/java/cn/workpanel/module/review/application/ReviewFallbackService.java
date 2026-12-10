package cn.workpanel.module.review.application;

import cn.workpanel.core.*;
import cn.workpanel.module.review.infrastructure.ReviewFallbackRepository;
import cn.workpanel.shared.application.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

@Service
public class ReviewFallbackService {
    private final ReviewFallbackRepository repo;
    private final CurrentActors actors;
    private final DesignatedAdministrator administrator;
    private final ReviewRoutingService routing;
    public ReviewFallbackService(ReviewFallbackRepository repo,CurrentActors actors,DesignatedAdministrator administrator,ReviewRoutingService routing){
        this.repo=repo;this.actors=actors;this.administrator=administrator;this.routing=routing;
    }
    private Actor require(Actor actor){var current=actors.fresh(actor);if(!administrator.allows(current.company(),current.id()))throw ApiError.forbidden();return current;}
    public Map<String,Object> get(Actor actor,String applicant){return repo.get(require(actor),applicant);}
    @Transactional public Map<String,Object> save(Actor request,String applicant,Map<String,Object> body){
        Actor actor=require(request);Db.fields(body,"reviewerId","version","reason");
        int version=cn.workpanel.module.review.domain.ReviewPolicy.expectedVersion(Collections.singletonMap("expectedVersion",body.get("version")));
        if(!(body.get("reviewerId") instanceof String reviewer)||reviewer.length()>200)throw ApiError.bad("INVALID_REVIEWER","审核人编号无效");
        String reason=Db.required(body,"reason");if(reason.length()>500)throw ApiError.bad("INVALID_FIELD","原因最多500字");
        repo.lock(actor,applicant,reviewer);require(actor);repo.save(actor,applicant,reviewer,version,reason);
        routing.organizationChanged(actor,"");return repo.get(actor,applicant);
    }
}
