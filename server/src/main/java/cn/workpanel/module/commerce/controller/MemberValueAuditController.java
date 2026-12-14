package cn.workpanel.module.commerce.controller;

import cn.workpanel.core.Actor;
import cn.workpanel.module.commerce.application.MemberValueAudit;
import cn.workpanel.module.commerce.application.MemberValueService;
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
    private final MemberValueService service;
    public MemberValueAuditController(MemberValueAudit audit,MemberValueService service){this.audit=audit;this.service=service;}
    /** 唯一管理员按客户、经办人、交易类型、上海业务日查本公司流水。无版本、无幂等键；范围无效400、越权403。 */
    @GetMapping
    public ResponseEntity<List<Map<String,Object>>> listMemberValueAudit(HttpServletRequest req,@ParameterObject @ModelAttribute MemberValueAudit.Filter filter,
            @RequestParam(defaultValue="0") int cursor,@RequestParam(defaultValue="30") int limit){
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(audit.page(Actor.current(req),filter,cursor,limit));
    }
    /** 指定有效管理员按姓名/会员编号/客户编号分页读本公司会员金额。未建账金额为null，金额为十进制字符串。
     * search含手机，1至100字、cursor>=0、limit 1..20；非法参数400、无权限403。只读，无版本/幂等键。
     */
    @io.swagger.v3.oas.annotations.Operation(operationId="listMemberValueAccounts",summary="会员客户金额目录",
        description="指定有效管理员查询本公司已绑定会员或已建金额账的客户。total为购卡实付累计，used为期初加消费减冲正，balance为待兑现余额，均为十进制字符串；未建账hasLedger=false且金额为null。search匹配姓名/会员编号/客户编号，最多100字；分页items/total/nextCursor。只读，无版本和幂等键。")
    @GetMapping("/accounts")
    public ResponseEntity<Map<String,Object>> listMemberValueAccounts(HttpServletRequest req,
            @RequestParam(defaultValue="") String search,@RequestParam(defaultValue="0") int cursor,@RequestParam(defaultValue="8") int limit){
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(audit.accounts(Actor.current(req),search,cursor,limit));
    }
    /** 指定管理员按客户编号、游标和条数读取金额与活动。无版本或幂等键，400分页错误、403无权、404不可见。 */
    @GetMapping("/accounts/{customerId}/detail")
    public ResponseEntity<Map<String,Object>> memberDetail(HttpServletRequest req,@PathVariable String customerId,
            @RequestParam(defaultValue="0") int cursor,@RequestParam(defaultValue="50") int limit){
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(audit.detail(Actor.current(req),customerId,cursor,limit));
    }
    /** 指定管理员按客户追加名称、金额、时间及备注，允许超额；幂等键必填、行锁无版本。201活动与汇总，400格式、403无权、404客户、409无账或冲突。 */
    @PostMapping("/accounts/{customerId}/activities")
    public ResponseEntity<Map<String,Object>> appendFeedback(HttpServletRequest req,@PathVariable String customerId,
            @RequestHeader("Idempotency-Key") String key,@RequestBody MemberValueService.Feedback input){
        return ResponseEntity.status(201).cacheControl(CacheControl.noStore()).body(service.appendFeedbackActivity(Actor.current(req),customerId,input,key));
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
