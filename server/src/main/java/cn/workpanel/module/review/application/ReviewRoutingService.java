package cn.workpanel.module.review.application;

import cn.workpanel.core.Actor;
import cn.workpanel.core.ApiError;
import cn.workpanel.core.Business;
import cn.workpanel.core.Db;
import cn.workpanel.module.customer.api.CustomerRoutingChanged;
import cn.workpanel.module.review.domain.ReviewPolicy;
import cn.workpanel.module.review.infrastructure.ReviewFallbackRepository;
import cn.workpanel.module.review.infrastructure.ReviewRecoveryRepository;
import cn.workpanel.module.review.infrastructure.ReviewRepository;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Determines who can decide a pending request. Never applies the candidate. */
@Service
public class ReviewRoutingService {
    private final ReviewRepository reviews;
    private final ReviewRecoveryRepository recovery;
    private final ReviewFallbackRepository fallbacks;
    private final boolean jobs;

    public ReviewRoutingService(ReviewRepository reviews, ReviewRecoveryRepository recovery,
                                ReviewFallbackRepository fallbacks,
                                @Value("${app.jobs-enabled}") boolean jobs) {
        this.reviews = reviews;
        this.recovery = recovery;
        this.fallbacks = fallbacks;
        this.jobs = jobs;
    }

    @Transactional(readOnly = true)
    public Map<String,Object> incidents(Actor actor, int cursor, int limit) {
        Business.page(cursor,limit);
        return recovery.openIncidents(actor,cursor,limit);
    }

    boolean assign(Actor applicant, String id, String mode, String kind) {
        String reviewer;
        boolean fallbackUsed = false;
        switch (mode) {
            case "ADMIN_MEMBERSHIP" -> reviewer = reviews.membershipReviewer(applicant.company(), applicant.id());
            case "CUSTOMER_TEAM" -> reviewer = reviews.customerReviewer(id);
            case "FOUNDER_PEER" -> throw new ApiError(409, "REVIEW_RULE_RETIRED", "旧创始人互审已停用，请重新提交");
            default -> {
                if (ReviewPolicy.OFFLINE_DELIVERY.equals(kind)) {
                    reviewer = reviews.offlineReviewer(applicant.company(), id);
                } else {
                    reviewer = reviews.directManager(applicant.company(), applicant.id());
                    if (reviewer.isBlank()) {
                        reviewer = fallbacks.configuredReviewer(applicant.company(), applicant.id());
                        fallbackUsed = !reviewer.isBlank();
                    }
                }
            }
        }
        int position = Math.toIntExact(reviews.lastPosition(id) + 1);
        if (reviewer.isBlank()) {
            reviews.clearFallback(id);
            boolean customer = ReviewPolicy.customerChange(kind);
            String cause = customer ? "请创始人配置客户服务团队" : switch (mode) {
                case "ADMIN_MEMBERSHIP" -> "缺少有效的入职审核人";
                default -> ReviewPolicy.OFFLINE_DELIVERY.equals(kind) ? "缺少合资格的交付审核人"
                        : "请核对员工直属关系或配置后备审核人";
            };
            recovery.open(id, position, cause);
            var recipients = new LinkedHashSet<>(recovery.recipients(applicant.company(), applicant.id(), customer));
            recipients.add(applicant.id());
            for (String recipient : recipients)
                reviews.notify(applicant, recipient, "REVIEW_UNASSIGNED", id, "review-unassigned:" + id + ":" + recipient + ":" + position);
            return false;
        }
        if (fallbackUsed) reviews.fallback(id, reviewer); else reviews.clearFallback(id);
        reviews.step(id, reviewer, applicant, position);
        recovery.resolve(id);
        reviews.notify(applicant, reviewer, "REVIEW_PENDING", id, "review:" + id + ":" + reviewer + ":" + position);
        return true;
    }

    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void customerChanged(CustomerRoutingChanged change) {
        for (var row : reviews.pendingCustomerRequests(change.actor().company(),change.customerId()))
            restoreLocked(row,change.actor());
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void organizationChanged(Actor editor,String exclude) {
        for (String id : reviews.pendingIds(editor.company())) {
            if (id.equals(exclude)) continue;
            var row = reviews.lockPending(editor.company(),id);
            if (row != null) restoreLocked(row,editor);
        }
    }

    @Scheduled(fixedDelay = 60000)
    @Transactional
    public void tick() {
        if (jobs) retryDue();
    }

    @Transactional
    public void retryDue() {
        for (var row : recovery.due()) {
            restoreLocked(row,null,false);
            recovery.checked(Db.str(row,"id"));
        }
    }

    /** Re-evaluates pending requests that used a fallback or had no reviewer after the company config changes. */
    @Transactional
    public void rerouteFallbacks(Actor editor, String company) {
        for (String id : reviews.pendingFallbackIds(company)) {
            var row = reviews.lockPending(company, id);
            if (row != null) restoreLocked(row, editor, true);
        }
    }

    private void restoreLocked(Map<String,Object> row,Actor editor) { restoreLocked(row,editor,false); }

    private void restoreLocked(Map<String,Object> row,Actor editor,boolean force) {
        String id = Db.str(row,"id"), kind = Db.str(row,"kind"), current = Db.str(row,"approval_mode");
        if ("LOG".equals(kind) || Set.of("TASK_RECIPIENT","FOUNDER_PEER").contains(current)) return;
        Actor applicant = reviews.actor(Db.str(row,"company_id"),Db.str(row,"applicant_id"));
        if (!"MEMBERSHIP".equals(kind) && (!"ACTIVE".equals(applicant.status()) || applicant.mustChange())) return;
        if (ReviewPolicy.OFFLINE_DELIVERY.equals(kind) && !ReviewPolicy.eligibleOfflineOperator(applicant)) return;
        String desired = "TASK_MANAGER".equals(current) ? current : ReviewPolicy.mode(applicant,kind);
        if (desired == null) return; // Only the applicant may explicitly continue an exempt historical request.
        String direct = "DIRECT_MANAGER".equals(desired)
                ? reviews.directManager(applicant.company(), applicant.id()) : "";
        boolean usingFallback = !reviews.fallbackReviewer(id).isBlank();
        if (!force && desired.equals(current) && !reviews.currentReviewerView(id).isEmpty()
                && !(usingFallback && !direct.isBlank())) return;
        reviews.supersedePending(id,"审核配置或有效权限已变更");
        reviews.clearFallback(id);
        if (!desired.equals(current)) reviews.mode(id,desired);
        if (!assign(applicant,id,desired,kind)) return;
        long position = reviews.lastPosition(id);
        recovery.recordAssignment(id,position,editor);
        reviews.notify(applicant,applicant.id(),"REVIEW_REASSIGNED",id,"review-restored:"+id+":"+position);
        if (editor != null) reviews.audit(editor,"REVIEW_AUTO_REROUTED",id,Map.of("approvalMode",current),
                Map.of("approvalMode",desired,"position",position),"按生效配置重新分配审核人");
    }
}
