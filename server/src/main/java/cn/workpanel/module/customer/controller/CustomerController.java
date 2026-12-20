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

/** 客户档案写入仅创始人，创始人读取本公司全部客户，其他人员仅读取已分享客户并按字段授权投影。 */
@RestController
@RequestMapping("/api/customers")
public class CustomerController {
    private final CustomerService service;
    private final cn.workpanel.module.customer.application.CustomerSharingService sharing;
    public CustomerController(CustomerService service,cn.workpanel.module.customer.application.CustomerSharingService sharing) { this.service=service;this.sharing=sharing; }
    /** 当前员工自己的有效跟进计划；只读，cursor/limit 分页，返回进度与客户 ID、到期时间和逾期标记。400 分页，403 无资格，无版本或幂等键。 */
    @GetMapping("/followup-plans")
    public List<Map<String,Object>> plans(HttpServletRequest r,@RequestParam(defaultValue="0") int cursor,@RequestParam(defaultValue="20") int limit){
        query(r,"cursor","limit");return sharing.plans(Actor.current(r),cursor,limit);
    }
    /** 在职已改密员工按名称字面检索本人已对接的未归档客户；只返回分页 ID/名称。无版本或幂等键；400 无效分页，403 身份无效。 */
    @Operation(operationId="discoverCustomerNames",summary="名称发现目录，不授予档案读取权")
    @GetMapping("/discovery")
    public Map<String,Object> discovery(HttpServletRequest r,@RequestParam(defaultValue="") String search,@RequestParam(defaultValue="0") int cursor,@RequestParam(defaultValue="20") int limit) {
        query(r,"search","cursor","limit");return sharing.discovery(Actor.current(r),search,cursor,limit);
    }
    static void query(HttpServletRequest r,String... names) {
        var allowed=Set.of(names);
        r.getParameterMap().forEach((name,values)->{if(!allowed.contains(name)||values.length!=1) throw ApiError.bad("UNKNOWN_FIELD","未知或重复查询参数");});
    }
    /** 先验客户权限，关联任务按原范围或 collection:tasks 读取。分页 items/total/nextCursor；非法分页 400，无客户权限 404。只读，无版本/幂等键。 */
    @Operation(operationId="listCustomerLinkedTasks",summary="客户关联任务，只读")
    @GetMapping("/{id}/tasks") public Map<String,Object> tasks(HttpServletRequest r,@PathVariable String id,@RequestParam(defaultValue="0") int cursor,@RequestParam(defaultValue="20") int limit) {
        query(r,"cursor","limit");return sharing.linkedTasks(Actor.current(r),id,cursor,limit);
    }
    /** v1关联任务只读详情；复核客户访问、有效标签及原任务范围/collection:tasks授权。404未关联、越权或跨公司；401鉴权。返回正式详情和历史，readOnly=true，无写权限、版本或幂等键。 */
    @io.swagger.v3.oas.annotations.Operation(summary="读取客户关联任务详情",description="v1只读；同时复核客户访问、有效标签关联、原任务范围或collection:tasks授权。返回正式详情及事件和readOnly=true；不附带评论、置顶、修改或验收权。401鉴权，404无客户访问、未关联、失权或跨公司。无版本或幂等键。")
    @GetMapping("/{id}/tasks/{task}") public Map<String,Object> task(HttpServletRequest r,@PathVariable String id,@PathVariable String task){query(r);return sharing.linkedTask(Actor.current(r),id,task);}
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
    @Operation(operationId="listCustomers",summary="分页查询客户",description="ACTIVE且已改密；FOUNDER读取全量，其他人仅返回已分享客户并按字段授权投影；ownerId匹配任一负责人。search仅匹配可见字段，最多100字；kind=INDIVIDUAL/ENTERPRISE；items/total/nextCursor。",
        parameters={@Parameter(name="lifecycleStage",in=ParameterIn.QUERY,schema=@Schema(type="string")),
            @Parameter(name="source",in=ParameterIn.QUERY,schema=@Schema(type="string")),
            @Parameter(name="tag",in=ParameterIn.QUERY,schema=@Schema(type="string")),
            @Parameter(name="ownerId",in=ParameterIn.QUERY,description="FOUNDER可用于筛选；不改变分配权限",schema=@Schema(type="string")),
            @Parameter(name="status",in=ParameterIn.QUERY,schema=@Schema(type="string",allowableValues={"ACTIVE","ARCHIVED"})),
            @Parameter(name="silentDays",in=ParameterIn.QUERY,description="未跟进天数",schema=@Schema(type="integer",minimum="1",maximum="9999")),
            @Parameter(name="sort",in=ParameterIn.QUERY,schema=@Schema(type="string",allowableValues={"updatedAt","lastFollowUpAt"}))})
    @GetMapping public Map<String,Object> list(HttpServletRequest r,@RequestParam(defaultValue="") String search,@RequestParam(defaultValue="") String kind,@RequestParam(defaultValue="0") int cursor,@RequestParam(defaultValue="20") int limit) {
        query(r,"search","kind","cursor","limit","lifecycleStage","source","tag","ownerId","status","silentDays","sort");
        return service.list(Actor.current(r),search,kind,filters(r),cursor,limit);
    }
    static Map<String,String> filters(HttpServletRequest r) {
        var result=new LinkedHashMap<String,String>();
        for(String key:List.of("lifecycleStage","source","tag","ownerId","status","silentDays","sort"))
            if(r.getParameter(key)!=null)result.put(key,r.getParameter(key));
        return result;
    }
    /** 本公司 FOUNDER 建档。带幂等键时检测疑似重复；同键同内容返回已建档案，同键异内容 409。不需版本。 */
    @Operation(operationId="createCustomer",summary="新建客户档案",description="仅FOUNDER；kind/name必填，对接人由有效分享窗口自动派生。可选联系方式、来源、生命周期、标签和企业字段及联系人；externalId及有效企业信用代码公司内唯一。支持Idempotency-Key；疑似重复409，核对后以confirmDuplicate=true提交。")
    @PostMapping @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> create(HttpServletRequest r,@RequestHeader(value="Idempotency-Key",required=false) String key,@RequestBody Map<String,Object> body) {
        query(r);return service.create(Actor.current(r),body,key);
    }
    /** 商城外部ID反查统一客户ID；供E同步会员/订单时使用。 */
    @Operation(operationId="customerByExternalId",summary="按商城外部ID查询客户",description="仅FOUNDER；externalId公司内唯一；不存在404；不跨公司。")
    @GetMapping("/external/{externalId}") public Map<String,Object> byExternal(HttpServletRequest r,@PathVariable String externalId) {
        query(r);return service.byExternal(Actor.current(r),externalId);
    }
    /** 客户详情含会员、权益列表和服务进度；D/E通过id关联。 */
    @Operation(operationId="customerDetail",summary="读取客户详情",description="仅FOUNDER可读取本公司完整资料；已分享员工按有效分享投影字段、owners和正式progress，可提交资料修改申请与跟进审核；pendingProgress仅申请人及创始人可见。未分享或跨公司404。")
    @GetMapping("/{id}") public Map<String,Object> detail(HttpServletRequest r,@PathVariable String id) {
        query(r);return service.detail(Actor.current(r),id);
    }
    /** 更新客户档案，必须带当前version；externalId冲突409。 */
    @Operation(operationId="updateCustomer",summary="更新客户档案",description="仅FOUNDER；带当前version，归档限创建人；省略contacts及扩展资料字段保留原值；联系人id用于维持既有授权。版本、外部ID或有效企业信用代码冲突409。")
    @PutMapping("/{id}") public Map<String,Object> update(HttpServletRequest r,@PathVariable String id,@RequestBody Map<String,Object> body) {
        query(r);return service.update(Actor.current(r),id,body);
    }
    /** 会员服务进度列表；按时间倒序。 */
    @Operation(operationId="listCustomerProgress",summary="读取正式客户跟进",description="创始人读取全部；对接人读取本人提交及单独授权的记录。无客户授权404；按提交时间倒序。from 含、to 不含，须带时区。无效筛选400。")
    @GetMapping("/{id}/progress") public List<Map<String,Object>> progress(HttpServletRequest r,@PathVariable String id,
            @RequestParam(required=false) String actorId,@RequestParam(required=false) String followUpType,
            @RequestParam(required=false) String from,@RequestParam(required=false) String to) {
        query(r,"actorId","followUpType","from","to");
        return service.progress(Actor.current(r),id,actorId,followUpType,from,to);
    }
    /** 创始人直存；已分享对接员工提交客户创建人审核。无档案版本要求，已归档409。 */
    @Operation(operationId="addCustomerProgress",summary="提交客户跟进",description="FOUNDER 201 APPROVED；已分享对接员工 202 PENDING_REVIEW，返回reviewId和审核人；stage 1–100字，note 1–1000字，followUpType必填；followUpOther、feedback、outcome、nextPlan、banquetPeriodId 可选，nextFollowUpAt 为日期或带时区时间；attachmentIds最多5个本人私有未占用附件。Idempotency-Key必填；同键同内容重放，异内容409。不改档案版本。")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode="201",description="已写入正式跟进")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode="202",description="已提交客户创建人审核")
    @PostMapping("/{id}/progress")
    public org.springframework.http.ResponseEntity<Map<String,Object>> addProgress(HttpServletRequest r,@PathVariable String id,@RequestHeader(value="Idempotency-Key",required=false) String key,@RequestBody Map<String,Object> body) {
        query(r);var result=service.addProgress(Actor.current(r),id,body,key);
        return org.springframework.http.ResponseEntity.status("PENDING_REVIEW".equals(result.get("status"))?202:201).body(result);
    }
}
