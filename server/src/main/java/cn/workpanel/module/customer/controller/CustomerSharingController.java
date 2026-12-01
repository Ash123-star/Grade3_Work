package cn.workpanel.module.customer.controller;

import cn.workpanel.core.Actor;
import cn.workpanel.module.customer.application.CustomerSharingService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.HttpStatus;
import java.util.*;

/** 客户资料条目和授权；错误遵循标准 ApiError：403角色/400输入/404归属/409版本。 */
@RestController
@RequestMapping("/api/customers/{customerId}")
public class CustomerSharingController {
    private final CustomerSharingService service;
    public CustomerSharingController(CustomerSharingService service) { this.service=service; }

    /** 创始人新增私有条目；title/content必填，version=0。不自动分享；可带Idempotency-Key，同键同内容返回同一条目，异内容409；无键每次独立创建。 */
    @PostMapping("/entries") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> create(HttpServletRequest r,@PathVariable String customerId,@RequestHeader(value="Idempotency-Key",required=false) String key,@RequestBody Map<String,Object> body) {
        return service.saveEntry(Actor.current(r),customerId,null,body,key);
    }
    /** 创始人修订条目；title/content及当前条目version必填，旧版409；现有授权继续指向该条目。 */
    @PutMapping("/entries/{entryId}")
    public Map<String,Object> update(HttpServletRequest r,@PathVariable String customerId,@PathVariable String entryId,@RequestBody Map<String,Object> body) {
        return service.saveEntry(Actor.current(r),customerId,entryId,body,null);
    }
    /** 创始人查看当前客户全部显式授权；同公司校验，不分页，读取无需幂等键/版本。 */
    @GetMapping("/grants")
    public List<Map<String,Object>> grants(HttpServletRequest r,@PathVariable String customerId) {
        return service.grants(Actor.current(r),customerId);
    }
    /** 创始人替换单个接收人授权；resources为field:name/entry:ID/progress:ID集合，空集合撤权。
     * 必须带当前客户version，成功递增并返回version；旧版409，未知资源/无效接收人400。
     * 重复请求使用旧版本拒绝，客户端重新读取确认结果；跨公司客户404。
     */
    @PutMapping("/grants/{recipientId}")
    public Map<String,Object> grant(HttpServletRequest r,@PathVariable String customerId,@PathVariable String recipientId,@RequestBody Map<String,Object> body) {
        return service.grant(Actor.current(r),customerId,recipientId,body);
    }
}
