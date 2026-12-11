package cn.workpanel.module.organization.controller;
import cn.workpanel.core.*;
import cn.workpanel.module.memory.application.*;
import cn.workpanel.module.memory.infrastructure.*;
import cn.workpanel.*;import cn.workpanel.module.organization.application.*;import cn.workpanel.module.organization.domain.ContractDates;import jakarta.servlet.http.HttpServletRequest;import org.springframework.web.bind.annotation.*;import java.util.*;
/** 员工档案兼容入口；全部读写限本公司配置管理账号。401未登录/403无权/404不存在/409版本冲突。 */
@RestController @RequestMapping("/api/hr") public class HrController {
 private final HrService service;private final ContractReminders reminders;private final HrAccess access;
 public HrController(HrService service,ContractReminders reminders,HrAccess access){this.service=service;this.reminders=reminders;this.access=access;}
 /** 查询管理账号本人最新100条合同提醒，实时授权且只读幂等。 */
 @GetMapping("/reminders") @io.swagger.v3.oas.annotations.Operation(operationId="hr_reminders") public Object reminders(HttpServletRequest r){return service.reminders(Actor.current(r));}
 /** 查询管理账号能力，非指定账号403，幂等。 */
 @GetMapping("/me") @io.swagger.v3.oas.annotations.Operation(operationId="hr_me") public Object me(HttpServletRequest r){return service.me(Actor.current(r));}
 /** 管理账号最小员工目录，不含身份证/手机号；幂等。 */
 @GetMapping("/employees") @io.swagger.v3.oas.annotations.Operation(operationId="hr_employees") public Object employees(HttpServletRequest r,@RequestParam(defaultValue="0")int cursor,@RequestParam(defaultValue="100")int limit){return service.people(Actor.current(r),cursor,limit);}
 /** 兼容旧客户端地址：已停用的分级授权一律403，无写入。 */
 @PutMapping("/grants/{id}") @io.swagger.v3.oas.annotations.Operation(operationId="hr_grant",deprecated=true,description="已停用的分级授权接口；有效请求返回403，不修改授权。") public Object grant(HttpServletRequest r,@PathVariable String id,@RequestBody Map<String,Object>b){throw ApiError.forbidden();}
 /** 更新职责，duties/version必填；非法400、旧版本409。 */
 @PutMapping("/employees/{id}/duties") @io.swagger.v3.oas.annotations.Operation(operationId="hr_duties") public Object duties(HttpServletRequest r,@PathVariable String id,@RequestBody Map<String,Object>b){service.duties(Actor.current(r),id,b);return Map.of("ok",true);}
 /** 分页查询，cursor>=0/limit1..100，幂等，不含附件正文。 */
 @GetMapping("/contracts") @io.swagger.v3.oas.annotations.Operation(operationId="hr_list",summary="分页查询员工合同",description="仅指定人事管理账号；employeeId 可选，计数及列表均按同公司员工过滤；无写入版本或幂等键；400 参数错误，403 无权限。") public Object list(HttpServletRequest r,@RequestParam(defaultValue="")String employeeId,@RequestParam(defaultValue="0")int cursor,@RequestParam(defaultValue="20")int limit){return service.list(Actor.current(r),employeeId,cursor,limit);}
 /** 合同详情及历史接收人字段；幂等，跨公司对象404。 */
 @GetMapping("/contracts/{id}") @io.swagger.v3.oas.annotations.Operation(operationId="hr_get") public Object get(HttpServletRequest r,@PathVariable String id){return service.get(Actor.current(r),id);}
 /** 查询不可修改的合同历史版本；跨公司对象404，只读幂等。 */
 @GetMapping("/contracts/{id}/history") @io.swagger.v3.oas.annotations.Operation(operationId="hr_history") public Object history(HttpServletRequest r,@PathVariable String id){return service.history(Actor.current(r),id);}
 /** 归档；employeeId/title/startsOn/endsOn/attachmentId/version=0；旧 recipients 仅接受管理账号本人，专用附件唯一。 */
 @PostMapping("/contracts") @io.swagger.v3.oas.annotations.Operation(operationId="hr_create") public Object create(HttpServletRequest r,@RequestBody Map<String,Object>b){return service.save(Actor.current(r),null,b);}
 /** 修订；字段同归档，version必填，附件不可替换，旧版本409。 */
 @PutMapping("/contracts/{id}") @io.swagger.v3.oas.annotations.Operation(operationId="hr_update") public Object update(HttpServletRequest r,@PathVariable String id,@RequestBody Map<String,Object>b){return service.save(Actor.current(r),id,b);}
 /** ADMIN手动补扫当天节点，无日期参数；幂等去重。 */
 @PostMapping("/reminders/run") @io.swagger.v3.oas.annotations.Operation(operationId="hr_run") public Object run(HttpServletRequest r){Actor a=access.require(Actor.current(r));return Map.of("queued",reminders.scan(ContractDates.today(),a.company()));}
}
