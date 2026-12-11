package cn.workpanel.module.review.application;

import cn.workpanel.core.Actor;
import cn.workpanel.core.ApiError;
import cn.workpanel.core.Db;
import cn.workpanel.module.review.infrastructure.ReviewFallbackRepository;
import cn.workpanel.shared.application.CurrentActors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Map;

/** Company-level fallback reviewer for non-CRM requests without a direct manager. */
@Service
public class ReviewFallbackService {
    private final ReviewFallbackRepository fallbacks;
    private final ReviewRoutingService routing;
    private final CurrentActors actors;

    public ReviewFallbackService(ReviewFallbackRepository fallbacks, ReviewRoutingService routing,
                                 CurrentActors actors) {
        this.fallbacks = fallbacks;
        this.routing = routing;
        this.actors = actors;
    }

    public Map<String,Object> get(Actor request) {
        Actor actor = actors.fresh(request);
        actor.requireAdmin();
        var result = new LinkedHashMap<>(fallbacks.config(actor.company()));
        result.put("candidates", fallbacks.candidates(actor.company(), ""));
        return result;
    }

    public Map<String,Object> candidates(Actor request) {
        Actor actor = actors.fresh(request);
        actor.requireAdmin();
        return Map.of("items", fallbacks.candidates(actor.company(), ""));
    }

    @Transactional
    public Map<String,Object> update(Actor request, Map<String,Object> body) {
        Actor actor = actors.fresh(request);
        actor.requireAdmin();
        Db.fields(body, "reviewerId", "version", "reason");
        int version = Db.version(body);
        String reason = Db.required(body, "reason");
        if (reason.length() > 500) throw ApiError.bad("INVALID_REASON", "配置原因最多500字");
        String reviewer = body.get("reviewerId") == null ? "" : Db.str(body, "reviewerId").trim();
        if (!reviewer.isEmpty()) fallbacks.requireEligible(actor.company(), reviewer);
        var before = fallbacks.config(actor.company());
        int current = before.get("version") instanceof Number n ? n.intValue() : 0;
        if (version != current) throw ApiError.conflict();
        if (reviewer.isEmpty()) {
            if (current > 0) fallbacks.clear(actor.company(), current);
        } else {
            fallbacks.save(actor.company(), reviewer, current, actor.id());
        }
        var after = fallbacks.config(actor.company());
        fallbacks.audit(actor, before, after, reason);
        routing.rerouteFallbacks(actor, actor.company());
        return get(actor);
    }
}
