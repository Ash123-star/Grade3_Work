package cn.workpanel.module.memory.controller;
import cn.workpanel.module.memory.application.*;
import cn.workpanel.module.memory.infrastructure.*;

import cn.workpanel.core.*;
import cn.workpanel.module.ai.application.AiApplicationService;
import cn.workpanel.module.memory.application.Development;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import java.util.*;

@RestController
@RequestMapping("/api/ai-maps/development")
public class DevelopmentController {
    final Development d; public DevelopmentController(Development d){this.d=d;}
    @GetMapping public Map<String,Object> latest(HttpServletRequest r,@RequestParam(defaultValue="PERSONAL") String domain,@RequestParam(defaultValue="") String scopeType,@RequestParam(defaultValue="") String scopeId) {Actor a=Actor.current(r);return d.latest(a,d.memory.scope(a,domain,scopeType,scopeId));}
    @PostMapping("/jobs") @ResponseStatus(org.springframework.http.HttpStatus.ACCEPTED) public Map<String,Object> create(HttpServletRequest r,@RequestBody Map<String,Object> b,@RequestHeader("Idempotency-Key") String key){return d.create(Actor.current(r),b,key);}
    @GetMapping("/jobs/{id}") public Map<String,Object> job(HttpServletRequest r,@PathVariable String id){return d.job(Actor.current(r),id);}
    @DeleteMapping("/jobs/{id}") public Map<String,Object> cancel(HttpServletRequest r,@PathVariable String id){d.cancel(Actor.current(r),id);return Map.of("state","CANCELLED");}
    @PostMapping("/jobs/{id}/retry") @ResponseStatus(org.springframework.http.HttpStatus.ACCEPTED) public Map<String,Object> retry(HttpServletRequest r,@PathVariable String id,@RequestHeader("Idempotency-Key") String key){return d.retry(Actor.current(r),id,key);}
    @GetMapping(value="/jobs/{id}/stream",produces="text/event-stream") public SseEmitter stream(HttpServletRequest r,@PathVariable String id){return d.stream(r.getHeader("Authorization"),id);}
    @GetMapping("/{id}/evidence") public Map<String,Object> evidence(HttpServletRequest r,@PathVariable String id,@RequestParam(defaultValue="0") int cursor,@RequestParam(defaultValue="30") int limit){Business.page(cursor,limit);var j=d.job(Actor.current(r),id);if(!j.get("state").equals("SUCCEEDED")) throw ApiError.conflict();var sources=AiApplicationService.maps(d.db.read(j.get("output")),"sources",50);return Map.of("items",sources.stream().skip(cursor).limit(limit).toList(),"total",sources.size());}
    @PostMapping("/{id}/feedback") public Map<String,Object> feedback(HttpServletRequest r,@PathVariable String id,@RequestBody Map<String,Object> b,@RequestHeader("Idempotency-Key") String key){
        Db.fields(b,"itemKey","type","comment");Actor a=d.memory.fresh(Actor.current(r));var j=d.job(a,id);if(!j.get("state").equals("SUCCEEDED")) throw ApiError.conflict();String type=Db.required(b,"type");if(!Set.of("HELPFUL","UNHELPFUL","DIRECTION_MISMATCH","TOO_DIFFICULT").contains(type)) throw ApiError.bad("FEEDBACK_TYPE","反馈类型无效");
        String item=Db.required(b,"itemKey");if(AiApplicationService.maps(d.db.read(j.get("output")),"suggestions",3).stream().noneMatch(s->item.equals(s.get("key")))) throw ApiError.bad("FEEDBACK_ITEM","条目不存在");if(key.isBlank()||key.length()>128) throw ApiError.bad("IDEMPOTENCY_REQUIRED","需要幂等键");
        String comment=AiApplicationService.sanitize(Db.str(b,"comment")); if(comment.length()>1000) throw ApiError.bad("FEEDBACK_LENGTH","反馈最多 1000 字");
        return d.tx.execute(t->{d.db.one("SELECT pg_advisory_xact_lock(hashtextextended(?,0))",a.id()+":feedback:"+key);
            var old=d.db.rows("SELECT analysis_id,item_key,type,comment FROM memory_feedback WHERE company_id=? AND actor_id=? AND request_key=?",a.company(),a.id(),key);
            if(!old.isEmpty()&&!old.getFirst().equals(Map.of("analysis_id",id,"item_key",item,"type",type,"comment",comment))) throw new ApiError(409,"IDEMPOTENCY_CONFLICT","幂等键已用于不同反馈");
            if(old.isEmpty()) d.db.update("INSERT INTO memory_feedback(id,company_id,analysis_id,actor_id,item_key,type,comment,request_key) VALUES (?,?,?,?,?,?,?,?)",Db.id(),a.company(),id,a.id(),item,type,comment,key);
            return Map.of("ok",true,"message","反馈已记录，下次分析会参考；事实类别保持原样");});
    }
}
