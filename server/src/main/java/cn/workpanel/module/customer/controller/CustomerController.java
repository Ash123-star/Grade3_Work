package cn.workpanel.module.customer.controller;
import cn.workpanel.core.*;
import cn.workpanel.module.memory.application.*;
import cn.workpanel.module.memory.infrastructure.*;

import cn.workpanel.*;
import cn.workpanel.module.customer.application.CustomerService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import java.util.*;

/** 客户档案写入仅创始人，管理员/创始人读取本公司全部客户，其他人员按条目授权；会员/权益操作仅 ADMIN 或 FOUNDER。 */
@RestController
@RequestMapping("/api/customers")
public class CustomerController {
    private final CustomerService service;
    private final cn.workpanel.module.customer.application.CustomerSharingService sharing;
    public CustomerController(CustomerService service,cn.workpanel.module.customer.application.CustomerSharingService sharing) { this.service=service;this.sharing=sharing; }
    /** 在职已改密员工按名称字面检索同公司未归档客户；只返回分页 ID/名称。无版本或幂等键；400 无效分页，403 身份无效。 */
    @Operation(operationId="discoverCustomerNames",summary="名称发现目录，不授予档案读取权")
    @GetMapping("/discovery")
    public Map<String,Object> discovery(HttpServletRequest r,@RequestParam(defaultValue="") String search,@RequestParam(defaultValue="0") int cursor,@RequestParam(defaultValue="20") int limit) {
        query(r,"search","cursor","limit");return sharing.discovery(Actor.current(r),search,cursor,limit);
    }
    static void query(HttpServletRequest r,String... names) {
        var allowed=Set.of(names);
        r.getParameterMap().forEach((name,values)->{if(!allowed.contains(name)||values.length!=1) throw ApiError.bad("UNKNOWN_FIELD","未知或重复查询参数");});
    }
    /** 有效客户授权与原任务读权限交集。分页 items/total/nextCursor；非法分页 400，无客户权限 404。只读，无版本/幂等键。 */
    @Operation(operationId="listCustomerLinkedTasks",summary="客户关联任务，只读")
    @GetMapping("/{id}/tasks") public Map<String,Object> tasks(HttpServletRequest r,@PathVariable String id,@RequestParam(defaultValue="0") int cursor,@RequestParam(defaultValue="20") int limit) {
        query(r,"cursor","limit");return sharing.linkedTasks(Actor.current(r),id,cursor,limit);
    }
    /** 创始人读取该客户可绑定的公司级标签及版本；非创始人 403，跨公司 404。只读，无幂等键。 */
    @Operation(operationId="listCustomerTaskLabels",summary="读取可绑定的公司级任务标签")
    @GetMapping("/{id}/task-labels") public List<Map<String,Object>> labels(HttpServletRequest r,@PathVariable String id) {
        query(r);return sharing.taskLabels(Actor.current(r),id);
    }
    /** 创始人按标签当前 version 绑定或解除 bound，返回新版本。旧版本、占用或重复操作 409，不重复写；无需幂等键。 */
    @Operation(operationId="bindCustomerTaskLabel",summary="维护稳定客户标签关联")
    @PutMapping("/{id}/task-labels/{label}") public Map<String,Object> bind(HttpServletRequest r,@PathVariable String id,@PathVariable String label,@RequestBody Map<String,Object> body) {
        query(r);return sharing.bindTaskLabel(Actor.current(r),id,label,body);
    }
    /** 本公司客户分页；search匹配姓名/电话/邮箱/外部ID，kind可选，cursor>=0，limit 1–100。 */
    @Operation(operationId="listCustomers",summary="分页查询客户",description="ACTIVE且已改密；ADMIN/FOUNDER查看本公司全部客户，其他人员仅看派发或授权范围；ownerId匹配任一负责人。search仅匹配可见字段，最多100字；kind=INDIVIDUAL/ENTERPRISE；items/total/nextCursor。",
        parameters={@Parameter(name="tier",in=ParameterIn.QUERY,schema=@Schema(type="string",allowableValues={"NORMAL","VIP"})),
            @Parameter(name="lifecycleStage",in=ParameterIn.QUERY,schema=@Schema(type="string")),
            @Parameter(name="source",in=ParameterIn.QUERY,schema=@Schema(type="string")),
            @Parameter(name="tag",in=ParameterIn.QUERY,schema=@Schema(type="string")),
            @Parameter(name="ownerId",in=ParameterIn.QUERY,description="ADMIN或FOUNDER可用于筛选；不改变分配权限",schema=@Schema(type="string")),
            @Parameter(name="status",in=ParameterIn.QUERY,schema=@Schema(type="string",allowableValues={"ACTIVE","ARCHIVED"})),
            @Parameter(name="silentDays",in=ParameterIn.QUERY,description="未跟进天数",schema=@Schema(type="integer",minimum="1",maximum="9999")),
            @Parameter(name="sort",in=ParameterIn.QUERY,schema=@Schema(type="string",allowableValues={"updatedAt","lastFollowUpAt"}))})
    @GetMapping public Map<String,Object> list(HttpServletRequest r,@RequestParam(defaultValue="") String search,@RequestParam(defaultValue="") String kind,@RequestParam(defaultValue="0") int cursor,@RequestParam(defaultValue="20") int limit) {
        query(r,"search","kind","cursor","limit","tier","lifecycleStage","source","tag","ownerId","status","silentDays","sort");
        return service.list(Actor.current(r),search,kind,filters(r),cursor,limit);
    }
    static Map<String,String> filters(HttpServletRequest r) {
        var result=new LinkedHashMap<String,String>();
        for(String key:List.of("tier","lifecycleStage","source","tag","ownerId","status","silentDays","sort"))
            if(r.getParameter(key)!=null)result.put(key,r.getParameter(key));
        return result;
    }
    /** 本公司 FOUNDER 建档。带幂等键时检测疑似重复；同键同内容返回已建档案，同键异内容 409。不需版本。 */
    @Operation(operationId="createCustomer",summary="新建客户档案",description="仅FOUNDER；kind/name必填，tier为NORMAL（默认）或VIP；ownerIds最多20名同公司在职员工，优先于旧ownerId。可选联系方式、商业分层、来源、生命周期、标签和企业字段及联系人；externalId及有效企业信用代码公司内唯一。支持Idempotency-Key；疑似重复409，核对后以confirmDuplicate=true提交。")
    @PostMapping @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> create(HttpServletRequest r,@RequestHeader(value="Idempotency-Key",required=false) String key,@RequestBody Map<String,Object> body) {
        query(r);return service.create(Actor.current(r),body,key);
    }
    /** 商城外部ID反查统一客户ID；供E同步会员/订单时使用。 */
    @Operation(operationId="customerByExternalId",summary="按商城外部ID查询客户",description="仅ADMIN或FOUNDER；externalId公司内唯一；不存在404；不跨公司。")
    @GetMapping("/external/{externalId}") public Map<String,Object> byExternal(HttpServletRequest r,@PathVariable String externalId) {
        query(r);return service.byExternal(Actor.current(r),externalId);
    }
    /** 客户详情含会员、权益列表和服务进度；D/E通过id关联。 */
    @Operation(operationId="customerDetail",summary="读取客户详情",description="ADMIN/FOUNDER读取本公司完整customer/membership/benefits/entries/progress；修改权限与会员金额专项授权保持独立；其他人员按负责人或授权范围投影字段、owners和正式progress；pendingProgress仅申请人及创始人可见。无授权或跨公司404。")
    @GetMapping("/{id}") public Map<String,Object> detail(HttpServletRequest r,@PathVariable String id) {
        query(r);return service.detail(Actor.current(r),id);
    }
    /** 更新客户档案，必须带当前version；externalId冲突409。 */
    @Operation(operationId="updateCustomer",summary="更新客户档案",description="仅FOUNDER；带当前version，tier仅NORMAL或VIP；ownerIds最多20人、空数组清空，省略时兼容ownerId，两者均省略保留原负责人；省略contacts及扩展资料字段保留原值；联系人id用于维持既有授权。版本、外部ID或有效企业信用代码冲突409。")
    @PutMapping("/{id}") public Map<String,Object> update(HttpServletRequest r,@PathVariable String id,@RequestBody Map<String,Object> body) {
        query(r);return service.update(Actor.current(r),id,body);
    }
    /** 绑定或更新商城会员；version=0表示首次绑定，已有会员必须带当前version。 */
    @Operation(operationId="upsertCustomerMembership",summary="绑定/更新商城会员",description="mallMemberId必填且公司内唯一；level/joinedAt/expiresAt/status可选；首次version=0，更新带当前version；仅ADMIN或FOUNDER。")
    @PutMapping("/{id}/membership") public Map<String,Object> membership(HttpServletRequest r,@PathVariable String id,@RequestBody Map<String,Object> body) {
        query(r);return service.membership(Actor.current(r),id,body);
    }
    /** 客户权益列表（年卡/商城会员等），含有效期与剩余次数所需字段。 */
    @Operation(operationId="listCustomerBenefits",summary="读取客户权益",description="仅ADMIN或FOUNDER；返回该客户全部权益；不跨公司。")
    @GetMapping("/{id}/benefits") public List<Map<String,Object>> benefits(HttpServletRequest r,@PathVariable String id) {
        query(r);return service.benefits(Actor.current(r),id);
    }
    /** 本公司管理员发放权益；不需要版本，归档拒绝新增，同键同请求返回已有权益，异内容409。 */
    @Operation(operationId="createCustomerBenefit",summary="发放客户权益",description="kind=ANNUAL_CARD/MALL_MEMBER/OTHER；name/validFrom/validTo必填；maxUses可选1–100000；仅ADMIN或FOUNDER；支持Idempotency-Key；已归档或键冲突409。")
    @PostMapping("/{id}/benefits") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> createBenefit(HttpServletRequest r,@PathVariable String id,@RequestHeader(value="Idempotency-Key",required=false) String key,@RequestBody Map<String,Object> body) {
        query(r);return service.createBenefit(Actor.current(r),id,body,key);
    }
    /** 权益核销历史；用于查年卡有效期与使用记录，按时间倒序。 */
    @Operation(operationId="listCustomerBenefitRedemptions",summary="读取权益核销历史",description="仅ADMIN或FOUNDER；校验权益属于该客户；按核销时间倒序；不跨公司。")
    @GetMapping("/{id}/benefits/{benefitId}/redemptions") public List<Map<String,Object>> redemptions(HttpServletRequest r,@PathVariable String id,@PathVariable String benefitId) {
        query(r);return service.redemptions(Actor.current(r),id,benefitId);
    }
    /** 权益核销；同一Idempotency-Key重复提交返回原结果，不重复扣次；过期/停用/次数用完409。 */
    @Operation(operationId="redeemCustomerBenefit",summary="核销客户权益",description="必须提供Idempotency-Key，note可选最多500字；同一key同权益只记一次；失效或超次409；仅ADMIN或FOUNDER。")
    @PostMapping("/{id}/benefits/{benefitId}/redemptions") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> redeem(HttpServletRequest r,@PathVariable String id,@PathVariable String benefitId,@RequestHeader(value="Idempotency-Key") String key,@RequestBody(required=false) Map<String,Object> body) {
        query(r);return service.redeem(Actor.current(r),id,benefitId,body==null?Map.of():body,key);
    }
    /** 会员服务进度列表；按时间倒序。 */
    @Operation(operationId="listCustomerProgress",summary="读取正式客户跟进",description="ADMIN/FOUNDER读取本公司全部；负责人读取正式跟进，其他获授权人员按本人、单条或集合授权读取。无客户授权404；按创建时间倒序。")
    @GetMapping("/{id}/progress") public List<Map<String,Object>> progress(HttpServletRequest r,@PathVariable String id) {
        query(r);return service.progress(Actor.current(r),id);
    }
    /** 创始人直存；在职负责人及有跟进权限者提交直属审核。无档案版本要求，已归档409。 */
    @Operation(operationId="addCustomerProgress",summary="提交客户跟进",description="FOUNDER 201 APPROVED；负责人或获授权人员 202 PENDING_REVIEW，返回reviewId和审核人；stage 1–100字，note最多1000字，followUpType默认OTHER，nextFollowUpAt可选ISO-8601；attachmentIds最多5个本人私有未占用附件。Idempotency-Key必填；同键同内容重放，异内容409。不改档案版本。")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode="201",description="已写入正式跟进")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode="202",description="已提交直属审核")
    @PostMapping("/{id}/progress")
    public org.springframework.http.ResponseEntity<Map<String,Object>> addProgress(HttpServletRequest r,@PathVariable String id,@RequestHeader(value="Idempotency-Key",required=false) String key,@RequestBody Map<String,Object> body) {
        query(r);var result=service.addProgress(Actor.current(r),id,body,key);
        return org.springframework.http.ResponseEntity.status("PENDING_REVIEW".equals(result.get("status"))?202:201).body(result);
    }
}
