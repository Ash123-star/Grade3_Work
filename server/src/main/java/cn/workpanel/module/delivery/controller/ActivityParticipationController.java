package cn.workpanel.module.delivery.controller;

import cn.workpanel.core.Actor;
import cn.workpanel.module.delivery.application.ActivityParticipationService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/offline-activities/{id}/participation")
public class ActivityParticipationController {
    private final ActivityParticipationService service;
    public ActivityParticipationController(ActivityParticipationService service){this.service=service;}
    /** 同公司 ADMIN/FOUNDER 分页查询去重 customers/employees；仅 ADMIN 可查询 unlinked 候选。无版本或幂等键，非法筛选400、越权403/404。 */
    @GetMapping
    public Map<String,Object> participation(HttpServletRequest request,@PathVariable String id,@RequestParam String group,
            @RequestParam(defaultValue="") String search,@RequestParam(defaultValue="0") int cursor,@RequestParam(defaultValue="20") int limit){
        return service.list(Actor.current(request),id,group,search,cursor,limit);
    }
    /** ADMIN 按明确活动、活动版本、记录 ID 到版本映射及原因批量关联，返回 linked；同键同载荷重放，跨公司404、待审/版本冲突409，整批回滚。 */
    @PostMapping
    public Map<String,Object> linkParticipation(HttpServletRequest request,@PathVariable String id,@RequestBody Map<String,Object> body,
            @RequestHeader("Idempotency-Key") String key){
        return service.link(Actor.current(request),id,body,key);
    }
}
