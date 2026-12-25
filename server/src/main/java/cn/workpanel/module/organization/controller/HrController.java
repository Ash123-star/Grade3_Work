package cn.workpanel.module.organization.controller;
import cn.workpanel.core.*;
import cn.workpanel.module.memory.application.*;
import cn.workpanel.module.memory.infrastructure.*;
import cn.workpanel.*;import cn.workpanel.module.message.application.MessageApplicationService;import cn.workpanel.module.organization.application.*;import cn.workpanel.module.organization.domain.ContractDates;import jakarta.servlet.http.HttpServletRequest;import org.springframework.web.bind.annotation.*;import java.util.*;
/** 员工档案与合同；全部读写限本公司配置管理账号。401未登录/403无权/404不存在/409版本冲突。 */
@RestController @RequestMapping("/api/hr") public class HrController {
 private final HrService service;private final ContractReminders reminders;private final MessageApplicationService messages;private final HrAccess access;
 public HrController(HrService service,ContractReminders reminders,MessageApplicationService messages,HrAccess access){this.service=service;this.reminders=reminders;this.messages=messages;this.access=access;}
 /** 指定 Web 管理员查询本公司已到期及 60 天内到期的已签合同。无参数，不分页，只读幂等。401 未登录，403 无权。 */
 @GetMapping("/reminders")
 @io.swagger.v3.oas.annotations.Operation(operationId="hr_reminders", summary="查询即将到期和已到期的合同",
     description="限指定Web管理员。按上海自然日返回本公司已到期和60天内到期的已签合同，每个合同一条。只读、无分页。401未登录，403无权。")
 public Object reminders(HttpServletRequest r) {
     return service.reminders(Actor.current(r));
 }
 /** 查询管理账号能力，非有效管理员403，幂等。 */
 @GetMapping("/me") @io.swagger.v3.oas.annotations.Operation(operationId="hr_me") public Object me(HttpServletRequest r){return service.me(Actor.current(r));}
 /** 管理账号最小员工目录，不含身份证/手机号；幂等。 */
 @GetMapping("/employees") @io.swagger.v3.oas.annotations.Operation(operationId="hr_employees") public Object employees(HttpServletRequest r,@RequestParam(defaultValue="0")int cursor,@RequestParam(defaultValue="100")int limit){return service.people(Actor.current(r),cursor,limit);}
 /** 更新职责，duties/version必填；非法400、旧版本409。 */
 @PutMapping("/employees/{id}/duties") @io.swagger.v3.oas.annotations.Operation(operationId="hr_duties") public Object duties(HttpServletRequest r,@PathVariable String id,@RequestBody Map<String,Object>b){service.duties(Actor.current(r),id,b);return Map.of("ok",true);}
 /** 更新员工月薪，monthlySalary（元，最多两位小数）与version必填；非法400、旧版本409。 */
 @PutMapping("/employees/{id}/salary") @io.swagger.v3.oas.annotations.Operation(operationId="hr_salary",summary="更新员工月薪",description="仅有效管理账号；monthlySalary为0至999999999.99元数值，version=0首次录入，旧版本409；返回monthlySalary与version。") public Object salary(HttpServletRequest r,@PathVariable String id,@RequestBody Map<String,Object>b){return service.salary(Actor.current(r),id,b);}
 /** 分页查询，cursor>=0/limit1..100，幂等，不含附件正文。 */
 @GetMapping("/contracts") @io.swagger.v3.oas.annotations.Operation(operationId="hr_list",summary="分页查询员工合同",description="仅有效管理员；employeeId、search（姓名或标题）、filter（ACTIVE/EXPIRING/EXPIRED/TERMINATED/HISTORY）可选，计数及列表均按同公司员工过滤；无写入版本或幂等键；400 参数错误，403 无权限。") public Object list(HttpServletRequest r,@RequestParam(defaultValue="")String employeeId,@RequestParam(defaultValue="")String search,@RequestParam(defaultValue="")String filter,@RequestParam(defaultValue="0")int cursor,@RequestParam(defaultValue="20")int limit){return service.list(Actor.current(r),employeeId,search,filter,cursor,limit);}
 /** 合同详情及历史接收人字段；幂等，跨公司对象404。 */
 @GetMapping("/contracts/{id}") @io.swagger.v3.oas.annotations.Operation(operationId="hr_get") public Object get(HttpServletRequest r,@PathVariable String id){return service.get(Actor.current(r),id);}
 /** 查询不可修改的合同历史版本；跨公司对象404，只读幂等。 */
 @GetMapping("/contracts/{id}/history") @io.swagger.v3.oas.annotations.Operation(operationId="hr_history") public Object history(HttpServletRequest r,@PathVariable String id){return service.history(Actor.current(r),id);}
 /** 归档；employeeId/title/startsOn/endsOn/signedOn/signedConfirmed=true/attachmentId/version=0；旧 recipients 仅接受管理账号本人，专用附件唯一。 */
 @PostMapping("/contracts") @io.swagger.v3.oas.annotations.Operation(operationId="hr_create") public Object create(HttpServletRequest r,@RequestBody Map<String,Object>b){return service.save(Actor.current(r),null,b);}
 /** 修订；字段同归档，version必填，必须上传新的本人签署件，旧版本409。 */
 @PutMapping("/contracts/{id}") @io.swagger.v3.oas.annotations.Operation(operationId="hr_update") public Object update(HttpServletRequest r,@PathVariable String id,@RequestBody Map<String,Object>b){return service.save(Actor.current(r),id,b);}
 /** 指定 Web 管理员为本公司当前合同提交新签署件。字段同修订，version 必填，截止日须延长。
  * 返回已续签的版本；无单独幂等键，非法字段或无效原件 400，失权 403，不可见 404，旧版或已终止 409。 */
 @PostMapping("/contracts/{id}/renew")
 @io.swagger.v3.oas.annotations.Operation(operationId="hr_renew", summary="续签员工合同",
     description="仅指定Web管理员。字段同修订，version为当前合同版本，须上传新签署件并延长截止日。返回续签后的合同及版本。无独立幂等键；非法输入400，失权403，不可见404，旧版或已终止409。")
 public Object renew(HttpServletRequest request, @PathVariable String id, @RequestBody Map<String,Object> body) {
     return service.renew(Actor.current(request), id, body);
 }

 /** 指定 Web 管理员按合同 ID、version、effectiveOn 和 reason 终止，返回新版本并停用账号、撤销会话。
  * 无独立幂等键；日期、原因错误或最后一个管理员400，失权403，不可见404，旧版或重复终止409。 */
 @PostMapping("/contracts/{id}/terminate")
 public Object terminate(HttpServletRequest request,@PathVariable String id,@RequestBody Map<String,Object> body){
     return service.terminate(Actor.current(request),id,body);
 }
 /** ADMIN手动补扫当天节点，无日期参数；幂等去重。 */
 @PostMapping("/reminders/run") @io.swagger.v3.oas.annotations.Operation(operationId="hr_run") public Object run(HttpServletRequest r){Actor a=access.require(Actor.current(r));int queued=reminders.scan(ContractDates.today(),a.company());messages.deliverNow();return Map.of("queued",queued);}
}
