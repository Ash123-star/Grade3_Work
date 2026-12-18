package cn.workpanel.module.task.application;

import cn.workpanel.core.Actor;
import cn.workpanel.core.Db;
import cn.workpanel.module.review.application.ReviewApplicationService;
import cn.workpanel.module.task.api.TaskApi;
import cn.workpanel.shared.api.ActorContext;
import cn.workpanel.shared.application.CurrentActors;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** AI 等跨模块调用的实际任务应用适配，始终复用普通任务校验并加入调用方事务。 */
@Service
public class DefaultTaskApplicationService implements TaskApi {
    private final TaskMovementApplication movements;
    private final CurrentActors actors;
    private final TaskDispatchService dispatch;
    private final TaskLifecycleService lifecycle;
    private final TaskRevisionService revisions;
    private final ReviewApplicationService reviews;

    public DefaultTaskApplicationService(
        CurrentActors actors,
        TaskDispatchService dispatch,
        TaskLifecycleService lifecycle,
        TaskRevisionService revisions,
        ReviewApplicationService reviews,
        TaskMovementApplication movements
    ) {
        this.movements = movements;
        this.actors = actors;
        this.dispatch = dispatch;
        this.lifecycle = lifecycle;
        this.revisions = revisions;
        this.reviews = reviews;
    }

    @Override
    public Map<String, Object> get(ActorContext actor, String id) {
        return dispatch.read(actors.fresh(actor), id);
    }

    @Override
    @Transactional
    public Map<String, Object> create(ActorContext actor, Map<String, Object> b, String key) {
        return dispatch.dispatch(actors.fresh(actor), b, key);
    }

    @Override
    @Transactional
    public Map<String, Object> appendEvent(ActorContext actor, String id, Map<String, Object> b) {
        return lifecycle.apply(actors.fresh(actor), id, b);
    }

    @Override
    @Transactional
    public Map<String, Object> requestReassignment(ActorContext context, String id, Map<String, Object> b) {
        Actor a = actors.fresh(context);
        var r = revisions.prepareReassignment(a, id, b);
        return reviews.create(a, "TASK_REASSIGN", id, r.version(), r.before(), r.candidate(), Db.required(b, "reason"));
    }

    @Override
    @Transactional
    public Map<String, Object> requestReschedule(ActorContext context, String id, Map<String, Object> b) {
        return movements.request(actors.fresh(context), id, b, null, null);
    }
}
