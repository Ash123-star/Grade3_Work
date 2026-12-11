package cn.workpanel.module.delivery.controller;

import cn.workpanel.core.Actor;
import cn.workpanel.module.delivery.application.CustomerParticipationService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/customers/{customer}/participations")
public class CustomerParticipationController {
    private final CustomerParticipationService service;
    public CustomerParticipationController(CustomerParticipationService service){this.service=service;}

    /** 在有效服务范围中登记本次参与；可选location/outcome和最多5份本人私有attachmentIds，可选debit须另具客户扣款授权。幂等键必填，无输入版本。
     * 返回 id/version 和可选 transactionId；非法输入400、无权403、余额不足或键冲突409，失败整体回滚。 */
    @PostMapping
    public ResponseEntity<Map<String,Object>> registerParticipation(HttpServletRequest request,@PathVariable String customer,
            @RequestHeader("Idempotency-Key") String key,@RequestBody CustomerParticipationService.Registration body){
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
            .body(service.register(Actor.current(request),customer,body,key));
    }
}
