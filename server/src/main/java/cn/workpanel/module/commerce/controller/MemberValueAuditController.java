package cn.workpanel.module.commerce.controller;

import cn.workpanel.core.Actor;
import cn.workpanel.module.commerce.application.MemberValueAudit;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/commerce/member-value-audit")
public class MemberValueAuditController {
    private final MemberValueAudit audit;
    public MemberValueAuditController(MemberValueAudit audit){this.audit=audit;}
    /** 唯一管理员按客户、经办人、交易类型、上海业务日查本公司流水。无版本、无幂等键；范围无效400、越权403。 */
    @GetMapping
    public ResponseEntity<List<Map<String,Object>>> listMemberValueAudit(HttpServletRequest req,@ParameterObject @ModelAttribute MemberValueAudit.Filter filter,
            @RequestParam(defaultValue="0") int cursor,@RequestParam(defaultValue="30") int limit){
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(audit.page(Actor.current(req),filter,cursor,limit));
    }
    /** 与查询相同权限与过滤器；导出 xlsx/csv，超过2000条拒绝，不截断；只读，无版本或幂等键。 */
    @GetMapping(value="/export",produces=MediaType.APPLICATION_OCTET_STREAM_VALUE)
    public ResponseEntity<byte[]> exportMemberValueAudit(HttpServletRequest req,@ParameterObject @ModelAttribute MemberValueAudit.Filter filter,
            @RequestParam(defaultValue="xlsx") String format){
        var file=audit.export(Actor.current(req),filter,format);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.parseMediaType(file.contentType()))
            .header(HttpHeaders.CONTENT_DISPOSITION,ContentDisposition.attachment().filename(file.filename(),StandardCharsets.UTF_8).build().toString()).body(file.bytes());
    }
}
