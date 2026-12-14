package cn.workpanel.module.review.application;
import cn.workpanel.core.*;
import cn.workpanel.module.memory.application.*;
import cn.workpanel.module.memory.infrastructure.*;

import cn.workpanel.*;
import cn.workpanel.module.review.domain.ReviewPolicy;
import cn.workpanel.module.review.infrastructure.ReviewFallbackRepository;
import cn.workpanel.module.review.infrastructure.ReviewRepository;
import cn.workpanel.module.review.api.ReviewActors;
import cn.workpanel.module.review.api.ReviewedRevisionApplication;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

/** 审核应用服务：MEMBERSHIP 保留管理员确认；创始人在业务权限内免审，不按创始人数互审；其余关键变更使用直属单级审核。 */
@org.springframework.stereotype.Service
public class ReviewApplicationService {
    final ReviewRepository repository;
    private final ReviewRoutingService routing;
    static final Set<String> SUPPORTED_KINDS=Set.of("POLICY","MEMBERSHIP","REVIEWER","USER","DEPARTMENT","TEAM","COMPANY_ITEM","LOG","TASK","TASK_REASSIGN","TASK_RESCHEDULE","MEMORY","PROCEDURE","TASK_CREATE","TASK_DELETE",ReviewPolicy.OFFLINE_DELIVERY,"CUSTOMER_UPDATE","CUSTOMER_ENTRY_UPDATE","CUSTOMER_ACCESS","CUSTOMER_FOLLOWUP");
    final Map<String,ReviewedRevisionApplication> applications;
    private final ReviewFallbackRepository fallbacks;
    private final cn.workpanel.shared.application.CommandKeys keys;

    public ReviewApplicationService(ReviewRepository repository,List<ReviewedRevisionApplication> handlers,
                                    ReviewRoutingService routing,ReviewFallbackRepository fallbacks,cn.workpanel.shared.application.CommandKeys keys) {
        this.keys=keys;
        this.repository=repository;
        this.routing=routing;
        this.fallbacks=fallbacks;
        Map<String,ReviewedRevisionApplication> registry=new HashMap<>();
        for(var handler:handlers) for(String kind:handler.kinds()) if(registry.putIfAbsent(kind,handler)!=null) throw new IllegalStateException("Duplicate reviewed revision handler: "+kind);
        if(!registry.keySet().equals(SUPPORTED_KINDS)) throw new IllegalStateException("Missing reviewed revision handler");
        this.applications=Map.copyOf(registry);
    }

    public Map<String,Object> list(Actor actor,int cursor,int limit) {
        actor=fresh(actor); Business.page(cursor,limit); return repository.list(actor,cursor,limit);
    }
    public Map<String,Object> customerQueue(Actor actor,int cursor,int limit,String queue){
        actor=fresh(actor);Business.page(cursor,limit);return repository.list(actor,cursor,limit,queue);
    }

    public Map<String,Object> pendingList(Actor actor,int cursor,int limit) {
        actor=fresh(actor);Business.page(cursor,limit);return repository.pendingList(actor,cursor,limit);
    }

    @Transactional
    public Map<String,Object> create(Actor actor,String kind,String target,int version,Object before,Map<String,Object> candidate,String reason) {
        actor=fresh(actor);
        if(!SUPPORTED_KINDS.contains(kind)) throw ApiError.bad("REVIEW_KIND","不支持的复核类型");
        requireKindAccess(actor,kind);
        if(kind.equals("LOG")) throw new ApiError(409,"DIRECT_CONTENT_REQUIRED","日报正文请使用24小时内直接更新接口");
        if(!kind.equals("MEMBERSHIP")&&!actor.status().equals("ACTIVE")) throw ApiError.forbidden();
        if(reason==null||reason.isBlank()) throw ApiError.bad("REASON_REQUIRED","关键变更需填写理由");
        String mode=ReviewPolicy.mode(actor,kind);
        String id=Db.id(); repository.create(id,actor,kind,target,version,before,candidate,reason,mode==null?"DIRECT_MANAGER":mode);
        repository.audit(actor,"REVIEW_REQUESTED",id,before,candidate,reason);
        var row=repository.request(actor.company(),id,false);
        if(mode==null) {
            apply(actor,row);
            repository.status(id,"APPROVED","FOUNDER_EXEMPT");
            repository.audit(actor,"REVIEW_APPROVED",id,Map.of("status","PENDING"),Map.of("status","APPROVED","decisionSource","FOUNDER_EXEMPT"),"创始人权限内免审");
            repository.notify(actor,actor.id(),"REVIEW_APPROVED",id,"review-result:"+id+":FOUNDER_EXEMPT");
        } else routing.assign(actor,id,mode,kind);
        return get(actor,id);
    }

    private static boolean proposal(Map<String,Object> row) {
        return "TASK_CREATE".equals(row.get("kind")) && Set.of("TASK_MANAGER","TASK_RECIPIENT").contains(row.get("approval_mode"));
    }
    /** Called only by task dispatch after validating the feature opt-in and candidate. */
    @Transactional public Map<String,Object> createTaskProposal(Actor actor,String target,Map<String,Object> candidate) {
        actor=fresh(actor); if(!actor.status().equals("ACTIVE")||actor.mustChange()) throw ApiError.forbidden();
        boolean exempt=actor.role().equals("FOUNDER")&&actor.dispatch();
        String id=Db.id(),mode=exempt?"TASK_RECIPIENT":"TASK_MANAGER";
        repository.create(id,actor,"TASK_CREATE",target,0,Map.of("founderExempt",exempt),candidate,"提出任务",mode);
        repository.audit(actor,"REVIEW_REQUESTED",id,Map.of(),candidate,"提出任务");
        if(!exempt) routing.assign(actor,id,mode,"TASK_CREATE");
        else advanceProposal(actor,actor,repository.request(actor.company(),id,true));
        return get(actor,id);
    }
    private void advanceProposal(Actor actor,Actor applicant,Map<String,Object> row) {
        String id=Db.str(row,"id"),company=applicant.company();
        if(!applicant.status().equals("ACTIVE")||applicant.mustChange()) throw ApiError.forbidden();
        var candidate=repository.json(row.get("candidate"));
        if(!java.time.OffsetDateTime.parse(Db.str(candidate,"deadline")).toInstant().isAfter(java.time.Instant.now())) throw new ApiError(409,"PROPOSAL_EXPIRED","期限已过，请修订后重提");
        boolean exempt=Boolean.TRUE.equals(repository.json(row.get("before_value")).get("founderExempt"));
        var approvals=repository.steps(id).stream().filter(s->"APPROVED".equals(s.get("state"))).map(s->Db.str(s,"reviewer_id")).toList();
        Actor authority;
        if(exempt) {
            if(!applicant.role().equals("FOUNDER")||!applicant.dispatch()) throw ApiError.forbidden();
            authority=applicant;
        } else {
            if(approvals.isEmpty() || !approvals.getFirst().equals(repository.directManager(company,applicant.id()))) throw new ApiError(409,"STALE_TASK_APPROVAL","直属关系已变更，请重新提交申请");
            authority=Actor.from(repository.proposalPerson(company,approvals.getFirst()));
        }
        String next=null;
        for(String target:Business.strings(candidate,"participants").stream().sorted().toList()) {
            var person=repository.proposalPerson(company,target);
            if(target.equals(applicant.id())||target.equals(authority.id())||approvals.contains(target)) continue;
            // Organization visibility includes peers and higher positions. It is not by itself an assignment right.
            boolean lower=rank(authority.role())>rank(Db.str(person,"role"));
            boolean companyExecutive=Set.of("GENERAL_MANAGER","DEPUTY_GENERAL_MANAGER").contains(Db.str(person,"business_position"));
            boolean assignable=authority.manager()&&authority.dispatch()&&authority.canSeeUser(person)&&lower&&!companyExecutive
                    && !repository.targetManagesAuthority(company,target,authority.id());
            if(!assignable && next==null) next=target;
        }
        if(next!=null) {
            repository.mode(id,"TASK_RECIPIENT"); int pos=(int)repository.lastPosition(id)+1;
            repository.step(id,next,applicant,pos); repository.notify(actor,next,"REVIEW_PENDING",id,"review:"+id+":"+next+":"+pos);
        } else {
            apply(actor,row); String source=exempt&&approvals.isEmpty()?"FOUNDER_EXEMPT":Db.str(row,"approval_mode");
            repository.status(id,"APPROVED",source);repository.audit(actor,"REVIEW_APPROVED",id,Map.of(),Map.of("decisionSource",source),"必要确认已完成");
            repository.notify(actor,applicant.id(),"REVIEW_APPROVED",id,"review-result:"+id+":0");
        }
    }
    private static int rank(String role) {
        return switch(role) { case "FOUNDER","ADMIN" -> 4; case "DIRECTOR" -> 3; case "LEADER" -> 2; default -> 1; };
    }

    public Map<String,Object> get(Actor actor,String id) {
        actor=fresh(actor);
        var row=repository.request(actor.company(),id,false);
        requireKindAccess(actor,Db.str(row,"kind"));
        if(!(ReviewPolicy.customerRequest(row.get("kind"))&&"FOUNDER".equals(actor.role()))
                &&!actor.id().equals(row.get("applicant_id"))&&!repository.canReadAssigned(id,actor.id())) throw ApiError.forbidden();
        return view(actor,row,id);
    }
    private Map<String,Object> view(Actor viewer,Map<String,Object> row,String id) {
        var result=new LinkedHashMap<>(row);
        result.remove("routing_checked_at");
        var steps=repository.steps(id);
        result.put("candidate",repository.json(row.get("candidate")));
        result.put("before_value",repository.json(row.get("before_value")));
        if(ReviewPolicy.customerChange(row.get("kind"))){
            String customer=Db.str(row,"target_id");
            String display=repository.customerDisplay(viewer,customer);
            result.put("display_references",Map.of("customers",Map.of(customer,display)));
            var before=repository.json(result.get("before_value"));before.put("customerVisibleName",display);result.put("before_value",before);
            if(!"CUSTOMER_ACCESS".equals(row.get("kind"))&&viewer.id().equals(row.get("applicant_id"))&&!"FOUNDER".equals(viewer.role())){
                var grants=repository.customerGrants(viewer,customer);
                var candidate=repository.json(result.get("candidate"));
                boolean covered=candidate.get("reviewResources") instanceof List<?> required
                    && !grants.isEmpty() && required.stream().allMatch(k->grants.contains(k) ||
                        k.toString().startsWith("contact:")&&grants.contains("field:contacts") ||
                        k.toString().startsWith("entry:")&&grants.contains("collection:entries"));
                if(!covered){
                    result.put("reason",null);
                    steps.forEach(s->s.put("reason",null));
                    result.put("before_value",Map.of());result.put("candidate",Map.of());
                }
                if(covered)for(String snapshot:List.of("before_value","candidate")){
                    var value=repository.json(result.get(snapshot));var fields=repository.json(value.get("changes"));
                    if(fields.get("contacts") instanceof List<?> contacts&&!grants.contains("field:contacts")){
                        var visible=contacts.stream().filter(c->c instanceof Map<?,?> m&&grants.contains("contact:"+m.get("id"))).toList();
                        if(visible.isEmpty())fields.remove("contacts");else fields.put("contacts",visible);
                    }
                    fields.keySet().removeIf(k->switch(Db.str(value,"changeType")){
                        case "PROFILE"->!k.equals("contacts")&&!grants.contains("field:"+k);case "ENTRY_UPDATE"->!grants.contains("entry:"+value.get("entryId"))&&!grants.contains("collection:entries");default->grants.isEmpty();});
                    value.put("changes",fields);result.put(snapshot,value);
                }
            }
            CustomerReviewDiff.minimizeContacts(repository.json(result.get("before_value")),
                repository.json(result.get("candidate")),result);
            var visible=repository.json(result.get("candidate"));if("CUSTOMER_ACCESS".equals(row.get("kind")))visible.put("requestedResources",visible.get("reviewResources"));visible.remove("reviewResources");result.put("candidate",visible);
        }else result.put("display_references",repository.displayReferences(Db.str(row,"company_id"),result.get("before_value"),result.get("candidate")));
        result.put("steps",steps);
        var current=repository.currentReviewerView(id);
        result.put("reviewer_id",current.getOrDefault("reviewer_id",null));
        result.put("reviewer_name",current.getOrDefault("reviewer_name",null));
        result.put("reviewer_configured",!current.isEmpty());
        result.put("reviewer_selectable","PENDING".equals(Db.str(row,"status"))
            && "DIRECT_MANAGER".equals(Db.str(row,"approval_mode"))
            && (viewer.id().equals(row.get("applicant_id")) || viewer.admin()));
        return result;
    }

    @Transactional
    public Map<String,Object> decide(Actor actor,String id,boolean approve,String reason,int expectedVersion) {
        repository.lockCustomerDecision(actor.company(),id);
        var row=repository.request(actor.company(),id,true);
        actor=repository.actor(actor.company(),actor.id());
        if(!actor.status().equals("ACTIVE")||actor.mustChange()) throw ApiError.forbidden();
        requireKindAccess(actor,Db.str(row,"kind"));
        ReviewPolicy.request(actor.id(),Db.str(row,"applicant_id"),Db.str(row,"status"));
        Actor applicant=repository.actor(Db.str(row,"company_id"),Db.str(row,"applicant_id"));
        requireKindAccess(applicant,Db.str(row,"kind"));
        if(((Number)row.get("expected_version")).intValue()!=expectedVersion) throw ApiError.conflict();
        var steps=repository.pending(id);
        if(steps.isEmpty()||!steps.getFirst().get("reviewer_id").equals(actor.id())) throw ApiError.forbidden();
        String mode=Db.str(row,"approval_mode");
        if(mode.equals("ADMIN_MEMBERSHIP")) {
            if(!Db.str(row,"kind").equals("MEMBERSHIP")||!actor.admin()||!actor.reviewer()) throw ApiError.forbidden();
        } else if(mode.equals("FOUNDER_PEER")) {
            throw new ApiError(409,"REVIEW_RULE_RETIRED","旧创始人互审已停用，请重新提交");
        } else if(proposal(row)&&mode.equals("TASK_RECIPIENT")) {
            if(!Business.strings(repository.json(row.get("candidate")),"participants").contains(actor.id())) throw ApiError.forbidden();
        } else if(ReviewPolicy.customerChange(row.get("kind"))) {
            if(!repository.customerReviewer(id).equals(actor.id())) throw ApiError.forbidden();
        } else if(ReviewPolicy.OFFLINE_DELIVERY.equals(row.get("kind"))) {
            if(!repository.offlineReviewer(actor.company(),id).equals(actor.id())) throw ApiError.forbidden();
        } else {
            String direct=repository.directManager(applicant.company(),applicant.id());
            boolean fallback=direct.isBlank() && mode.equals("DIRECT_MANAGER")
                && actor.id().equals(row.get("fallback_reviewer_id")) && fallbacks.eligible(actor.company(),actor.id());
            if(!direct.equals(actor.id())&&!fallback) throw ApiError.forbidden();
        }
        ReviewPolicy.reason(approve,reason);
        if(reason==null) reason="";
        repository.decideStep(steps.getFirst().get("id"),approve,reason);
        String source=Set.of("ADMIN_MEMBERSHIP","FOUNDER_PEER","CUSTOMER_TEAM").contains(mode)?mode:"DIRECT_MANAGER";
        if(proposal(row)) {
            repository.audit(actor,"TASK_PROPOSAL_DECISION",id,Map.of(),Map.of("stage",mode,"approved",approve),reason);
            if(approve) advanceProposal(actor,applicant,row);
            else { repository.status(id,"REJECTED",mode); repository.notify(actor,applicant.id(),"REVIEW_REJECTED",id,"review-result:"+id+":0"); }
            return view(actor,repository.request(actor.company(),id,false),id);
        }
        if(!approve) {
            if("CUSTOMER_FOLLOWUP".equals(row.get("kind")))repository.releaseFollowup(actor.company(),id);
            repository.status(id,"REJECTED",source);
        }
        else { apply(actor,row); repository.status(id,"APPROVED",source); }
        repository.audit(actor,approve?"REVIEW_APPROVED":"REVIEW_REJECTED",id,Map.of("status","PENDING"),Map.of("status",approve?"APPROVED":"REJECTED","decisionSource",source),reason);
        repository.notify(actor,applicant.id(),approve?"REVIEW_APPROVED":"REVIEW_REJECTED",id,"review-result:"+id+":"+expectedVersion);
        // 此次合法决定可能同时改变组织关系；响应沿用决定时已验证的权限，避免成功应用后读取失败回滚。
        return view(actor,repository.request(actor.company(),id,false),id);
    }

    @Transactional
    public Map<String,Object> reroute(Actor actor,String id) {
        actor=fresh(actor);
        var row=repository.request(actor.company(),id,true);
        requireKindAccess(actor,Db.str(row,"kind"));
        if(!actor.id().equals(row.get("applicant_id"))) throw ApiError.forbidden();
        if(Db.str(row,"status").equals("APPROVED")&&Db.str(row,"decision_source").equals("FOUNDER_EXEMPT")) return view(actor,row,id);
        if(proposal(row)) throw new ApiError(409,"PROPOSAL_REROUTE_UNSUPPORTED","不能跳过任务确认，请重新提交申请");
        if(Db.str(row,"approval_mode").equals("FOUNDER_PEER")) throw new ApiError(409,"REVIEW_RULE_RETIRED","旧创始人互审已作废，请重新提交");
        if(!row.get("status").equals("PENDING")) throw ApiError.conflict();
        // 历史已决定步骤只作为审计保留，不阻止仍待审的申请按当前关系重新路由。
        if(Db.str(row,"kind").equals("LOG")) throw new ApiError(409,"DIRECT_CONTENT_REQUIRED","历史日报审核候选已停用");
        repository.supersedePending(id,"申请人按当前审核规则重新路由");
        String mode=ReviewPolicy.mode(actor,Db.str(row,"kind"));
        if(mode==null) {
            // 用户明确继续历史申请时才应用；仍经所属模块的当前权限和目标版本校验。
            apply(actor,row); repository.status(id,"APPROVED","FOUNDER_EXEMPT");
            repository.audit(actor,"REVIEW_APPROVED",id,Map.of("status","PENDING"),Map.of("status","APPROVED","decisionSource","FOUNDER_EXEMPT"),"创始人明确继续历史申请");
            repository.notify(actor,actor.id(),"REVIEW_APPROVED",id,"review-result:"+id+":FOUNDER_EXEMPT");
        } else { repository.mode(id,mode); routing.assign(actor,id,mode,Db.str(row,"kind")); }
        repository.audit(actor,"REVIEW_REROUTED",id,Map.of("approvalMode",Db.str(row,"approval_mode")),Map.of("approvalMode",mode==null?"FOUNDER_EXEMPT":mode),"按当前有效关系替换待审步骤，保留历史决定");
        return get(actor,id);
    }

    /** 撤回尚未处理的线下业务申请；原申请人已失权时，由当前公司管理员清理。 */
    @Transactional
    public Map<String,Object> withdrawOffline(Actor actor,String id) {
        var row=repository.request(actor.company(),id,true);
        actor=fresh(actor);
        if(!ReviewPolicy.OFFLINE_DELIVERY.equals(row.get("kind")) || !ReviewPolicy.eligibleOfflineOperator(actor)) throw ApiError.forbidden();
        Actor applicant=repository.actor(actor.company(),Db.str(row,"applicant_id"));
        if(!actor.id().equals(applicant.id()) && (!actor.admin() || ReviewPolicy.eligibleOfflineOperator(applicant))) throw ApiError.forbidden();
        if("SUPERSEDED".equals(row.get("status"))) return Map.of("id",id,"status","SUPERSEDED");
        if(!"PENDING".equals(row.get("status"))) throw ApiError.conflict();
        String reason=actor.id().equals(applicant.id())?"申请人撤回线下业务申请":"管理员清理已失权申请";
        repository.supersedePending(id,reason);
        repository.status(id,"SUPERSEDED",null);
        repository.audit(actor,"REVIEW_WITHDRAWN",id,Map.of("status","PENDING"),Map.of("status","SUPERSEDED"),reason);
        return Map.of("id",id,"status","SUPERSEDED");
    }

    /** 待分派直属审核申请的合格后备审核人；申请人本人或 ADMIN 可读，只读幂等。 */
    public Map<String,Object> reviewerCandidates(Actor actor,String id) {
        actor=fresh(actor);
        var row=repository.request(actor.company(),id,false);
        assignable(actor,row);
        return Map.of("items",fallbacks.candidates(actor.company(),Db.str(row,"applicant_id")));
    }

    /** 显式指派后备审核人：申请人仅在尚未分配时可用，ADMIN 可替换；禁止自审。
     * 非待审409，无资格人员400；指派与通知、审计同事务，重复指派创建新步骤并作废旧步骤。 */
    @Transactional
    public Map<String,Object> selectReviewer(Actor actor,String id,String reviewer,int expectedVersion) {
        actor=fresh(actor);
        var row=repository.request(actor.company(),id,true);
        assignable(actor,row);
        String applicantId=Db.str(row,"applicant_id");
        if(reviewer.equals(applicantId)) throw new ApiError(403,"SELF_REVIEW","禁止审核自己的申请");
        fallbacks.requireEligible(actor.company(),reviewer);
        if(actor.id().equals(applicantId) && !repository.currentReviewerView(id).isEmpty())
            throw new ApiError(409,"REVIEWER_ASSIGNED","已有审核人，申请人不能更换");
        repository.supersedePending(id,"显式后备审核人指派");
        repository.fallback(id,reviewer);
        int position=Math.toIntExact(repository.lastPosition(id)+1);
        Actor applicant=repository.actor(actor.company(),applicantId);
        repository.assignedStep(id,reviewer,applicant,position,actor);
        repository.notify(applicant,reviewer,"REVIEW_PENDING",id,"review:"+id+":"+reviewer+":"+position);
        repository.notify(applicant,applicant.id(),"REVIEW_REASSIGNED",id,"review-explicit:"+id+":"+position);
        repository.audit(actor,"REVIEW_REVIEWER_ASSIGNED",id,Map.of(),Map.of("reviewerId",reviewer,"position",position),"显式指派后备审核人");
        return get(actor,id);
    }
    private void assignable(Actor actor,Map<String,Object> row) {
        requireKindAccess(actor,Db.str(row,"kind"));
        if(!actor.id().equals(row.get("applicant_id")) && !actor.admin()) throw ApiError.forbidden();
        if(!Db.str(row,"status").equals("PENDING")) throw ApiError.conflict();
        if(!"DIRECT_MANAGER".equals(Db.str(row,"approval_mode")))
            throw new ApiError(409,"REVIEWER_SELECTION_UNSUPPORTED","该审核类型不使用后备审核人选择");
    }

    private Actor fresh(Actor actor) {
        Actor current=repository.actor(actor.company(),actor.id());
        if(current.status().equals("DISABLED")||current.mustChange()) throw ApiError.forbidden();
        return current;
    }

    private static void requireKindAccess(Actor actor,String kind) {
        if(ReviewPolicy.customerChange(kind)&&(!"ACTIVE".equals(actor.status())||actor.mustChange()))throw ApiError.forbidden();
        if(kind.equals(ReviewPolicy.OFFLINE_DELIVERY)&&!ReviewPolicy.eligibleOfflineOperator(actor)) throw ApiError.forbidden();
    }

    void apply(Actor approver,Map<String,Object> row) {
        String kind=Db.str(row,"kind"),target=Db.str(row,"target_id");
        int version=((Number)row.get("expected_version")).intValue();
        var candidate=repository.json(row.get("candidate"));
        Actor applicant=repository.actor(Db.str(row,"company_id"),Db.str(row,"applicant_id"));
        if((!applicant.status().equals("ACTIVE")||applicant.mustChange())&&!kind.equals("MEMBERSHIP")) throw ApiError.forbidden();
        var application=applications.get(kind);
        if(application==null) throw ApiError.bad("REVIEW_KIND","不支持的复核类型");
        if("CUSTOMER_ACCESS".equals(kind)||"CUSTOMER_FOLLOWUP".equals(kind))candidate.put("sourceRequest",row.get("id"));
        application.apply(proposal(row)?"TASK_CREATE_CONFIRMED":kind,ReviewActors.context(applicant),ReviewActors.context(approver),target,version,candidate,Db.str(row,"reason"));
        if(ReviewPolicy.customerChange(kind))repository.customerApproved(approver,row);
        repository.audit(approver,"REVISION_APPLIED",target,repository.json(row.get("before_value")),candidate,Db.str(row,"reason"));
        // 人员停用、改角色、改直属上级或新增管理员审核人会改变其他待审申请的有效审核人，在同一事务内重新分配。
        if(kind.equals("USER")||kind.equals("REVIEWER")) routing.organizationChanged(approver,Db.str(row,"id"));
    }

    @Transactional public Map<String,Object> withdrawCustomer(Actor request,String id,String key){
        Actor actor=fresh(request);var row=repository.request(actor.company(),id,true);
        if(!"ACTIVE".equals(actor.status())||!ReviewPolicy.customerRequest(row.get("kind"))||!actor.id().equals(row.get("applicant_id")))throw ApiError.forbidden();
        if("CUSTOMER_FOLLOWUP".equals(row.get("kind")))
            return keys.execute(actor,"CRM_FOLLOWUP_WITHDRAW",key,Map.of("id",id),()->withdraw(actor,id,row));
        return withdraw(actor,id,row);
    }
    private Map<String,Object> withdraw(Actor actor,String id,Map<String,Object> row){
        if(!"PENDING".equals(row.get("status")))throw ApiError.conflict();
        if("CUSTOMER_FOLLOWUP".equals(row.get("kind")))repository.releaseFollowup(actor.company(),id);
        repository.supersedePending(id,"申请人撤回");repository.status(id,"SUPERSEDED",null);
        repository.audit(actor,"REVIEW_WITHDRAWN",id,Map.of("status","PENDING"),Map.of("status","SUPERSEDED"),"申请人撤回");
        return Map.of("id",id,"status","SUPERSEDED");
    }
}
