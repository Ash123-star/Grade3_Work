package cn.workpanel.module.ai.controller;
import cn.workpanel.core.*;
import cn.workpanel.module.memory.application.*;
import cn.workpanel.module.memory.infrastructure.*;

import cn.workpanel.*;
import cn.workpanel.module.ai.application.AiApplicationService;
import cn.workpanel.module.ai.application.AiConfirmationService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import java.time.Instant;
import java.util.*;

/** AI 与 AI 地图 HTTP 适配器。模型只生成带来源草稿，确认后才调用普通任务流程。 */
@RestController
@RequestMapping("/api")
public class AiHttpController {
    private final AiApplicationService ai;
    private final Db db;
    private final AiConfirmationService confirmations;

    public AiHttpController(AiApplicationService ai, Db db, AiConfirmationService confirmations) {
        this.ai = ai;
        this.db = db;
        this.confirmations = confirmations;
    }

    /** 创建本人AI异步草稿：date/period/purpose/focusSourceId及scope=SELF/AUTHORIZED（默认后者）；实时授权过滤并脱敏。无版本/幂等键；无效400、失权403、限流429、未配置503。后台和重试保留范围。 */
    @PostMapping("/ai/jobs")
    public Map<String, Object> create(HttpServletRequest r, @RequestBody Map<String, Object> b) {
        return ai.create(Actor.current(r), b);
    }

    /** 查询本人 AI job。来源失权时重新校验并拒绝返回；跨用户读取返回 404/403。 */
    @GetMapping("/ai/jobs/{id}")
    public Map<String, Object> get(HttpServletRequest r, @PathVariable String id) {
        Actor a = Actor.current(r);
        var job = ai.job(a, id);
        if (job.get("output") instanceof Map<?, ?> o) ai.validateSources(a, db.read(db.write(o)));
        return job;
    }

    /** 取消本人仍在运行的 AI job。取消只影响草稿状态，不创建业务写入。 */
    @DeleteMapping("/ai/jobs/{id}")
    public Map<String, Object> cancel(HttpServletRequest r, @PathVariable String id) {
        ai.cancel(Actor.current(r), id);
        return Map.of("ok", true);
    }

    /** 重试本人失败且未产生有效输出的 job；沿用限流和每日预算。 */
    @PostMapping("/ai/jobs/{id}/retry")
    public Map<String, Object> retry(HttpServletRequest r, @PathVariable String id) {
        return ai.retry(Actor.current(r), id);
    }

    /** 编辑 AI 草稿。请求含 version 和候选内容；来源必须仍在权限范围内，冲突返回 409。 */
    @PutMapping("/ai/jobs/{id}/draft")
    @org.springframework.transaction.annotation.Transactional
    public Map<String, Object> edit(HttpServletRequest r, @PathVariable String id, @RequestBody Map<String, Object> b) {
        Db.fields(b, "version", "summary", "sourceIds", "nodes", "actions");
        Actor a = Actor.current(r);
        var job = get(r, id);
        if (!job.get("state").equals("SUCCEEDED")) throw ApiError.conflict();
        var candidate = new LinkedHashMap<>(b);
        candidate.remove("version");
        var output = ai.validate(db.write(candidate), db.read(job.get("input")));
        ai.validateSources(a, output);
        var before = db.read(job.get("output"));
        output.put("generatedAt", before.get("generatedAt"));
        output.put("editedAt", Instant.now().toString());
        Db.conflict(db.update("UPDATE ai_jobs SET output=?::jsonb,version=version+1 WHERE id=? AND company_id=? AND owner_id=? AND state='SUCCEEDED' AND version=?", db.write(output), id, a.company(), a.id(), Db.version(b)));
        db.update("DELETE FROM ai_map_edges WHERE source_id IN (SELECT id FROM ai_map_nodes WHERE job_id=?) OR target_id IN (SELECT id FROM ai_map_nodes WHERE job_id=?)", id, id);
        db.update("DELETE FROM ai_map_nodes WHERE job_id=?", id);
        var nodes = AiApplicationService.maps(output, "nodes", 10);
        for (int n = 0; n < nodes.size(); n++) {
            db.update("INSERT INTO ai_map_nodes(id,company_id,owner_id,job_id,body) VALUES (?,?,?,?,?::jsonb)", id + ":" + n, a.company(), a.id(), id, db.write(nodes.get(n)));
        }
        db.audit(a, "AI_DRAFT_EDITED", id, before, output, "人工编辑建议草稿");
        return get(r, id);
    }

    /** 读取本人 AI job 的流式输出；SSE 结束后仍需 GET 获取最终结构化结果。 */
    @GetMapping(value = "/ai/jobs/{id}/stream", produces = "text/event-stream")
    public SseEmitter stream(HttpServletRequest r, @PathVariable String id) {
        return ai.stream(r.getHeader("Authorization"), id);
    }

    /** 查询本人最近 AI 用量。需要登录；返回每日 token 和 job 数量，不返回供应商密钥。 */
    @GetMapping("/ai/usage")
    public Map<String, Object> usage(HttpServletRequest r) {
        Actor a = Actor.current(r);
        return Map.of("dailyLimit", ai.dailyLimit(), "usage", db.rows("SELECT (created_at AT TIME ZONE 'UTC')::date AS date,sum(tokens) AS tokens,count(*) AS jobs FROM ai_jobs WHERE company_id=? AND owner_id=? GROUP BY 1 ORDER BY 1 DESC LIMIT 30", a.company(), a.id()));
    }

    /** 获取本人 AI 地图节点和关系。来源失权节点被过滤。 */
    @GetMapping("/ai-maps")
    public Map<String, Object> map(HttpServletRequest r) {
        Actor a = Actor.current(r);
        var nodes = db.rows("SELECT n.* FROM ai_map_nodes n WHERE n.company_id=? AND n.owner_id=? ORDER BY n.id LIMIT 100", a.company(), a.id());
        nodes.removeIf(n -> {
            try {
                var body = db.read(n.get("body"));
                ai.validateSources(a, Map.of("sourceIds", Business.strings(body, "sourceIds"), "nodes", List.of(), "actions", List.of()));
                return false;
            } catch (ApiError e) {
                return true;
            }
        });
        var valid = new HashSet<String>();
        nodes.forEach(n -> valid.add(Db.str(n, "id")));
        var edges = db.rows("SELECT * FROM ai_map_edges WHERE company_id=? AND owner_id=? ORDER BY id LIMIT 100", a.company(), a.id());
        edges.removeIf(e -> !valid.contains(e.get("source_id")) || !valid.contains(e.get("target_id")));
        return Map.of("nodes", nodes, "edges", edges);
    }

    /** 新增本人 AI 地图边。请求含 sourceId、targetId、label；节点必须属于本人可见范围。 */
    @PostMapping("/ai-maps/edges")
    public Map<String, Object> edge(HttpServletRequest r, @RequestBody Map<String, Object> b) {
        Db.fields(b, "sourceId", "targetId", "label");
        Actor a = Actor.current(r);
        String source = Db.required(b, "sourceId"), target = Db.required(b, "targetId");
        if (source.equals(target)) throw ApiError.bad("SELF_EDGE", "节点不能依赖自身");
        for (String node : List.of(source, target)) {
            var n = db.one("SELECT body FROM ai_map_nodes WHERE id=? AND company_id=? AND owner_id=?", node, a.company(), a.id());
            var body = db.read(n.get("body"));
            ai.validateSources(a, Map.of("sourceIds", Business.strings(body, "sourceIds"), "nodes", List.of(), "actions", List.of()));
        }
        String id = Db.id();
        db.update("INSERT INTO ai_map_edges VALUES (?,?,?,?,?,?::jsonb)", id, a.company(), a.id(), source, target, db.write(Map.of("label", Db.str(b, "label"))));
        return Map.of("id", id);
    }

    /** 原子确认本人SUCCEEDED草稿：version/actionIndex/task及1–128位Idempotency-Key必填；重验来源/派发权限。旧版本409、无效400、失权403/404；同键同内容重放、异内容409。返回TASK_CREATE审核结果，按正常单级/创始人规则生效。 */
    @PostMapping("/ai/jobs/{id}/confirm-task")
    public Map<String, Object> confirm(HttpServletRequest r, @PathVariable String id, @RequestBody Map<String, Object> b, @RequestHeader("Idempotency-Key") String key) {
        return confirmations.confirm(Actor.current(r), id, b, key);
    }
}
