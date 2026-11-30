package cn.workpanel.module.memory.controller;
import cn.workpanel.module.memory.application.*;
import cn.workpanel.module.memory.infrastructure.*;

import cn.workpanel.core.*;
import cn.workpanel.module.memory.application.Memory;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
@RequestMapping("/api/ai-memories")
public class MemoryController {
    public final Memory m; public MemoryController(Memory m) { this.m=m; }
    @GetMapping public Map<String,Object> list(HttpServletRequest r,@RequestParam(defaultValue="PERSONAL") String domain,@RequestParam(defaultValue="") String scopeType,@RequestParam(defaultValue="") String scopeId,@RequestParam(defaultValue="0") int cursor,@RequestParam(defaultValue="30") int limit) { Actor a=Actor.current(r); return m.list(a,m.scope(a,domain,scopeType,scopeId),cursor,limit); }
    @GetMapping("/preferences/me") public Map<String,Object> preferences(HttpServletRequest r) { return m.preferences(Actor.current(r)); }
    @PutMapping("/preferences/me") public Map<String,Object> preferences(HttpServletRequest r,@RequestBody Map<String,Object> b) { return m.preferences(Actor.current(r),b); }
    @PostMapping public Map<String,Object> create(HttpServletRequest r,@RequestBody Map<String,Object> b) { return m.create(Actor.current(r),b); }
    @PostMapping("/{id}/revisions") public Map<String,Object> revise(HttpServletRequest r,@PathVariable String id,@RequestBody Map<String,Object> b) { return m.revise(Actor.current(r),id,b,false); }
    @PostMapping("/{id}/confirm") public Map<String,Object> confirm(HttpServletRequest r,@PathVariable String id,@RequestBody Map<String,Object> b) { return m.revise(Actor.current(r),id,b,true); }
    @DeleteMapping("/{id}") @ResponseStatus(org.springframework.http.HttpStatus.ACCEPTED) public Map<String,Object> forget(HttpServletRequest r,@PathVariable String id,@RequestHeader("If-Match") String v) { return m.forget(Actor.current(r),id,Db.version(Map.of("version",v.replace("\"","")))); }
    @GetMapping("/forget-jobs/{id}") public Map<String,Object> forgetJob(HttpServletRequest r,@PathVariable String id) { Actor a=m.fresh(Actor.current(r)); return m.database().one("SELECT id,state,error FROM memory_forget_jobs WHERE company_id=? AND owner_id=? AND id=?",a.company(),a.id(),id); }
    @PostMapping("/backfill") public Map<String,Object> backfill(HttpServletRequest r,@RequestParam(defaultValue="0") int cursor,@RequestParam(defaultValue="50") int limit) { return m.backfill(Actor.current(r),cursor,limit); }
    @PostMapping("/index-rebuild") @ResponseStatus(org.springframework.http.HttpStatus.ACCEPTED) public Map<String,Object> rebuildIndex(HttpServletRequest r,@RequestHeader("Idempotency-Key") String key) { return m.rebuildIndex(Actor.current(r),key); }
    @GetMapping("/index-rebuild/{id}") public Map<String,Object> indexJob(HttpServletRequest r,@PathVariable String id) { return m.indexJob(Actor.current(r),id); }
    @PostMapping("/index-jobs/{id}/retry") @ResponseStatus(org.springframework.http.HttpStatus.ACCEPTED) public Map<String,Object> retryIndexJob(HttpServletRequest r,@PathVariable String id) { return m.retryIndexJob(Actor.current(r),id); }
    @GetMapping("/knowledge-status") public Map<String,Object> status(HttpServletRequest r,@RequestParam(defaultValue="PERSONAL") String domain,@RequestParam(defaultValue="") String scopeType,@RequestParam(defaultValue="") String scopeId) {
        Actor a=Actor.current(r); var rows=m.eligible(a,m.scope(a,domain,scopeType,scopeId),true);
        var active=rows.stream().filter(x->x.get("status").equals("ACTIVE")).toList(); Set<String> ids=new HashSet<>(); active.forEach(x->ids.add(Db.str(x,"id")));
        String version=Db.str(m.database().one("SELECT active_version FROM knowledge_index_state WHERE company_id=?",a.company()),"active_version");
        long ready=m.database().rows("SELECT DISTINCT c.memory_id FROM knowledge_chunks c JOIN memory_items m ON m.company_id=c.company_id AND m.id=c.memory_id AND m.version=c.memory_version WHERE c.company_id=? AND c.chunker_version=? AND c.index_state='READY'",a.company(),version).stream().filter(x->ids.contains(x.get("memory_id"))).count();
        return Map.of("memories",active.size(),"indexedMemories",ready,"indexingMemories",active.size()-ready,"candidates",rows.stream().filter(x->x.get("status").equals("CANDIDATE")).count());
    }
}
