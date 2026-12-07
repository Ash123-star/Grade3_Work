package cn.workpanel.module.commerce.controller;

import cn.workpanel.core.Actor;
import cn.workpanel.module.commerce.application.MemberValueService;
import cn.workpanel.module.commerce.application.MemberReconciliationService;
import cn.workpanel.module.commerce.domain.MemberValueImport;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping(value="/api/commerce/member-value/{customer}",produces=MediaType.APPLICATION_JSON_VALUE)
public class MemberValueController {
    private final MemberValueService service;
    private final MemberReconciliationService reconciliation;
    public MemberValueController(MemberValueService service,MemberReconciliationService reconciliation){this.service=service;this.reconciliation=reconciliation;}
    private static <T> ResponseEntity<T> privateResult(T value){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(value);}
    /** 指定管理员确认单客户原表及各单会员实付。幂等键必传；同号变更、期初不完整409，不接受客户端余额或版本。 */
    @PostMapping(value="/imports",consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<Map<String,Object>> confirmMemberValue(HttpServletRequest req,@PathVariable String customer,
            @RequestHeader("Idempotency-Key") String key,@RequestPart MultipartFile file,@RequestPart MemberValueImport.Confirmation confirmation)throws IOException{
        try(var stream=file.getInputStream()){
            return privateResult(service.confirm(Actor.current(req),customer,file.getOriginalFilename(),stream.readNBytes(1048577),confirmation,key));
        }
    }
    /** 当前有金额摘要权限才可读；返回十进制金额和可空到期日，非会员404，未授权403；不需版本或幂等键。 */
    @GetMapping
    public ResponseEntity<Map<String,Object>> memberValueSummary(HttpServletRequest req,@PathVariable String customer){
        return privateResult(service.summary(Actor.current(req),customer));
    }
    /** 独立明细权限；cursor/limit 分页返回该客户流水，越权403，参数错误400；只读，无版本或幂等键。 */
    @GetMapping("/entries")
    public ResponseEntity<List<Map<String,Object>>> memberValueHistory(HttpServletRequest req,@PathVariable String customer,
            @RequestParam(defaultValue="0") int cursor,@RequestParam(defaultValue="50") int limit){
        return privateResult(service.history(Actor.current(req),customer,cursor,limit));
    }
    /** 仅当前有效的客户消费授权；必传幂等键，余额由事务锁校验，不用客户端版本。余额不足409、失权403。 */
    @PostMapping("/debits")
    public ResponseEntity<Map<String,Object>> debitMemberValue(HttpServletRequest req,@PathVariable String customer,
            @RequestHeader("Idempotency-Key") String key,@RequestBody MemberValueService.Debit command){
        return privateResult(service.debit(Actor.current(req),customer,command,key));
    }
    public record Reversal(String reason){}
    /** 对当前可见的同客户服务扣款；需有效消费授权和 Idempotency-Key，无输入版本。返回交易 id/balance；
     * 非法金额400，失权403，服务不匹配404，余额不足或已有有效扣款409。 */
    @PostMapping("/deliveries/{delivery}/debit")
    public ResponseEntity<Map<String,Object>> debitDelivery(HttpServletRequest req,@PathVariable String customer,
            @PathVariable String delivery,@RequestHeader("Idempotency-Key") String key,@RequestBody MemberValueService.Debit command){
        return privateResult(service.debit(Actor.current(req),customer,delivery,command,key));
    }
    /** 指定管理员凭外部逐笔编号补记实际消费。Idempotency-Key 必填，expectedUsed 校验当前已用；
     * 返回 id/balance/used；金额或凭据无效400，失权403，快照过时、余额不足或凭据重复409。 */
    @PostMapping("/imports/{source}/external-use")
    public ResponseEntity<Map<String,Object>> reconcileExternalUse(HttpServletRequest req,@PathVariable String customer,
            @PathVariable String source,@RequestHeader("Idempotency-Key") String key,@RequestBody MemberReconciliationService.ExternalUse command){
        return privateResult(reconciliation.record(Actor.current(req),customer,source,command,key));
    }
    /** 指定管理员按原消费全额冲正，原因与幂等键必填，无客户端版本；重复冲正409，越权403。 */
    @PostMapping("/debits/{id}/reversal")
    public ResponseEntity<Map<String,Object>> reverseMemberDebit(HttpServletRequest req,@PathVariable String customer,@PathVariable String id,
            @RequestHeader("Idempotency-Key") String key,@RequestBody Reversal command){
        return privateResult(service.reverse(Actor.current(req),customer,id,command.reason(),key));
    }
}
