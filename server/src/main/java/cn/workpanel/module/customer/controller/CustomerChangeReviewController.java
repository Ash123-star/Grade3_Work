package cn.workpanel.module.customer.controller;

import cn.workpanel.core.Actor;
import cn.workpanel.module.customer.application.CustomerChangeReviewService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
@RequestMapping("/api/customers/{id}")
public class CustomerChangeReviewController{
    private final CustomerChangeReviewService service;
    public CustomerChangeReviewController(CustomerChangeReviewService service){this.service=service;}
    /** 跟踪员工申请变更：expectedVersion、changes、reason 必填。同键重放返回回执；隐藏字段403、不可见客户404、版本冲突409。 */
    @Operation(operationId="submitCustomerChangeRequest",summary="提交客户修改申请",description="已获授权的非创始人。changeType为PROFILE、ENTRY_UPDATE、ENTRY_CREATE或PARTICIPATION_UPDATE；需expectedVersion、reason、changes，更新条目需entryId，参与修改需deliveryId及参与版本并按客户服务团队审核。必填Idempotency-Key；未授权字段或失权403、不可见客户404、版本冲突409，成功202。")
    @PostMapping("/change-requests") @ResponseStatus(HttpStatus.ACCEPTED)
    public Map<String,Object> submit(HttpServletRequest request,@PathVariable String id,@RequestHeader("Idempotency-Key") String key,@RequestBody Map<String,Object> body){
        return service.submit(Actor.current(request),id,body,key);
    }
    /** 创始人读取该客户所有申请；当前获授权员工仅读取本人历史。只读、无版本号与幂等键，不可见客户404。 */
    @Operation(operationId="listCustomerChangeRequests",summary="查询客户修改申请",description="创始人看该客户全部，当前获授权员工仅看本人并按现行授权裁剪差异；不可见客户404。")
    @GetMapping("/change-requests") public List<Map<String,Object>> history(HttpServletRequest request,@PathVariable String id){
        return service.list(Actor.current(request),id);
    }
    /** 同公司在职已改密员工申请只读范围；服务端取得目标版本，不接收申请人指定的审核人或写权限。 */
    @Operation(operationId="requestCustomerReadAccess",summary="申请客户读取权",description="resources、reason 必填，endsAt 可空或为含时区的未来时间；必填 Idempotency-Key。返回申请编号及状态，非法范围400、不可见客户404、存在待审申请409。")
    @PostMapping("/access-requests") @ResponseStatus(HttpStatus.ACCEPTED)
    public Map<String,Object> requestAccess(HttpServletRequest request,@PathVariable String id,@RequestHeader("Idempotency-Key") String key,@RequestBody Map<String,Object> body){
        return service.requestAccess(Actor.current(request),id,body,key);
    }
}
