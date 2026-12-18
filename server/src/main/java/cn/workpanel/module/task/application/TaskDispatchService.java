package cn.workpanel.module.task.application;
import cn.workpanel.module.task.controller.*;
import cn.workpanel.module.task.domain.*;
import cn.workpanel.module.task.dto.*;
import cn.workpanel.module.task.infrastructure.*;

import cn.workpanel.core.Actor;
import cn.workpanel.core.ApiError;
import cn.workpanel.core.Db;
import cn.workpanel.module.review.application.ReviewApplicationService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

/** 任务派发：校验 → 幂等锁 → 重放/冲突/新建，所有写入在同一事务内。 */
@Service
public class TaskDispatchService {
    public final Db db; final ReviewApplicationService reviews; final ScheduleConstraints constraints;
    @Autowired
    public TaskDispatchService(Db db,ReviewApplicationService reviews,ScheduleConstraints constraints) { this.db=db;this.reviews=reviews;this.constraints=constraints; }
    public TaskDispatchService(Db db,ReviewApplicationService reviews) {this(db,reviews,new ScheduleConstraints(false));}

    @Transactional
    public Map<String,Object> dispatch(Actor a,Map<String,Object> raw,String key) {
        return dispatch(a,raw,key,null);
    }

    @Transactional public Map<String,Object> dispatch(Actor a,Map<String,Object> raw,String key,String constraintRevision) {
        return submit(a,raw,key,constraintRevision,false);
    }
    @Transactional public Map<String,Object> submit(Actor a,Map<String,Object> raw,String key,String constraintRevision,boolean proposal) {
        if(proposal) { if(!"ACTIVE".equals(a.status())||a.mustChange()) throw ApiError.forbidden(); }
        else a.requireDispatch();
        if(key==null||key.isBlank()||key.length()>128) throw ApiError.bad("IDEMPOTENCY_REQUIRED","需要 1–128 位幂等键");
        TaskDraft d=TaskDraftNormalizer.normalize(raw);
        // 事务级锁把同一派发人同一键的并发请求串行化。
        db.one("SELECT pg_advisory_xact_lock(hashtextextended(?,0))",a.id()+":"+key);
        var old=db.rows("SELECT * FROM idempotency_keys WHERE actor_id=? AND key=?",a.id(),key);
        if(!old.isEmpty()) {
            var record=old.getFirst(); int version=((Number)record.get("hash_version")).intValue();
            String stored=Db.str(record,"request_hash");
            boolean matches=version==1?TaskDraftNormalizer.legacyHash(db,raw).equals(stored):version==2&&TaskDraftNormalizer.matchesHash(db,d,stored);
            if(!matches) throw new ApiError(409,"IDEMPOTENCY_CONFLICT","同一幂等键内容不同");
            String reviewId=Db.str(record,"review_id");
            if(!reviewId.isBlank()) {
                var receipt=reviews.get(a,reviewId);
                if(proposal!=Set.of("TASK_MANAGER","TASK_RECIPIENT").contains(Db.str(receipt,"approval_mode"))) throw new ApiError(409,"IDEMPOTENCY_CONFLICT","同一幂等键不能切换派发策略");
                return receipt;
            }
            if(proposal) throw ApiError.conflict();
            return detail(TaskAccess.issued(db,a,Db.str(record,"task_id")));
        }
        if(constraintRevision!=null) { constraints.match(constraintRevision);constraints.validate(d.startAt(),d.deadline()); }
        TaskParticipants.validate(db,a,d,!proposal); TaskLabels.validate(db,a,d); TaskAttachments.verify(db,a,null,d.attachments());
        String id=Db.id(); var body=d.body();
        var request=proposal ? reviews.createTaskProposal(a,id,body) : reviews.create(a,"TASK_CREATE",id,0,Map.of(),body,"创建任务");
        db.update("INSERT INTO idempotency_keys(company_id,actor_id,key,request_hash,task_id,hash_version,review_id) VALUES (?,?,?,?,?,2,?)",a.company(),a.id(),key,TaskDraftNormalizer.hash(db,d),id,Db.str(request,"id"));
        return request;
    }

    public Map<String,Object> read(Actor a,String id) {
        var task=TaskAccess.readable(db,a,id,false);var result=detail(task);
        var pin=db.rows("SELECT pinned_at FROM task_pins WHERE user_id=? AND task_id=?",a.id(),id);
        result.put("pinned",!pin.isEmpty()); result.put("pinnedAt",pin.isEmpty()?null:pin.getFirst().get("pinned_at"));
        result.put("capabilities",Map.of("reschedule",constraints.mayMove(a,task)));result.put("scheduleConstraints",constraints.view());return result;
    }

    public Map<String,Object> detail(Map<String,Object> task) { return TaskView.of(db,task,TaskTimeline.list(db,Db.str(task,"id"))); }
}
