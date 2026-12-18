package cn.workpanel.module.message.controller;
import cn.workpanel.core.*;
import cn.workpanel.module.memory.application.*;
import cn.workpanel.module.memory.infrastructure.*;

import cn.workpanel.*;
import cn.workpanel.module.message.application.MessageApplicationService;
import cn.workpanel.module.message.application.NotificationQueryService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import java.util.Arrays;
import java.util.Map;

/** 通知查询、已读和 SSE 接口；写入由事务 outbox 负责，客户端只消费消息。 */
@RestController
@RequestMapping("/api/notifications")
public class NotificationController {
    private final NotificationQueryService queries;
    private final MessageApplicationService messages;
    private final Db db;
    private static boolean web(HttpServletRequest r){return Boolean.TRUE.equals(r.getAttribute("webAdmin"));}

    public NotificationController(NotificationQueryService queries, MessageApplicationService messages, Db db) {
        this.queries = queries;
        this.messages = messages;
        this.db = db;
    }

    /** 本人通知分页；可选type/category/search/unreadOnly，摘要执行当前对象授权，未读数为全量；非法400、鉴权401/403、限流429；只读无需版本或幂等键。 */
    @GetMapping
    public ResponseEntity<?> list(HttpServletRequest r, @RequestParam(defaultValue = "0") int cursor, @RequestParam(defaultValue = "30") int limit, @RequestParam(required = false) String type, @RequestParam(required = false) String category, @RequestParam(required = false) String search, @RequestParam(defaultValue = "false") boolean unreadOnly) {
        // Always authorize and render current summaries before checking a private validator.
        var actor = Actor.current(r);
        var result = queries.list(actor, cursor, limit, type, category, search, unreadOnly,web(r));
        String etag = "W/\"" + Db.hash(actor.company() + ":" + actor.id() + ":" + db.write(result)) + "\"";
        var response = ResponseEntity.status(HttpStatus.OK).eTag(etag).header("Cache-Control", "private, no-cache").header("Vary", "Authorization");
        String validator = r.getHeader("If-None-Match");
        if (validator != null && Arrays.stream(validator.split(",")).map(String::trim).anyMatch(v -> v.equals("*") || v.replaceFirst("^W/", "").equals(etag.replaceFirst("^W/", "")))) {
            return ResponseEntity.status(304).eTag(etag).header("Cache-Control", "private, no-cache").header("Vary", "Authorization").build();
        }
        return response.body(result);
    }

    /** 将本人全部通知标记为已读；幂等，无版本字段；鉴权401/403、限流429。 */
    @PostMapping("/read-all")
    public Map<String, Object> readAll(HttpServletRequest r) {
        return queries.readAll(Actor.current(r),web(r));
    }

    /** 标记本人单条通知；幂等，范围外或不存在409，无版本字段；鉴权401/403、限流429。 */
    @PostMapping("/{id}/read")
    public Map<String, Object> read(HttpServletRequest r, @PathVariable String id) {
        return queries.read(Actor.current(r), id,web(r));
    }

    /** 建立通知 SSE 流。Last-Event-ID 用于断线重放；会话撤销或序号非法时终止/返回 400。 */
    @GetMapping(value = "/stream", produces = "text/event-stream")
    public SseEmitter stream(HttpServletRequest r, @RequestHeader(value = "Last-Event-ID", defaultValue = "0") long sequence) {
        if (sequence < 0) throw ApiError.bad("INVALID_SEQUENCE", "序号不能为负");
        return messages.stream(r.getHeader("Authorization"), sequence,web(r));
    }
}
