package cn.workpanel.module.review.application;

import cn.workpanel.module.review.api.ReviewApi;
import cn.workpanel.shared.api.ActorContext;
import cn.workpanel.shared.application.CurrentActors;
import java.util.Map;
import org.springframework.stereotype.Service;

/** 复核公共适配器；仅提供受权审核详情查询，不提供 AI 审批工具。 */
@Service
public class DefaultReviewApi implements ReviewApi {
    private final ReviewApplicationService service;
    private final CurrentActors actors;

    public DefaultReviewApi(ReviewApplicationService service, CurrentActors actors) {
        this.service = service;
        this.actors = actors;
    }

    @Override
    public Map<String, Object> get(ActorContext a, String id) {
        return service.get(actors.fresh(a), id);
    }
}
