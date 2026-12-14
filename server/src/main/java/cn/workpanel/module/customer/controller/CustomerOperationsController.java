package cn.workpanel.module.customer.controller;

import cn.workpanel.core.Actor;
import cn.workpanel.module.customer.application.CustomerOperationsService;
import cn.workpanel.module.customer.domain.CustomerOperations.*;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

@RestController
@RequestMapping("/api/customer-operations")
public class CustomerOperationsController {
    private final CustomerOperationsService service;
    public CustomerOperationsController(CustomerOperationsService service){this.service=service;}

    /** 当前有效 ADMIN；无参数，返回本公司客户分布、账本合计与团队覆盖。只读无版本及幂等键，失权403。 */
    @Operation(operationId="customerOperationsOverview",summary="管理员客户经营统计",description="仅有效 ADMIN。本公司 counts、wallet（十进制字符串）、team、trend，上海自然日。")
    @GetMapping
    public Map<String,Object> overview(HttpServletRequest r){return service.overview(Actor.current(r));}

    /** ADMIN 明细/提醒，filter、OWNER 必填的 owner、姓名、处理状态及分页，返回 items/total。只读无版本及幂等键，400/403。 */
    @Operation(operationId="listCustomerOperations",summary="管理员客户明细与提醒",description="仅 ADMIN。offset>=0，limit 1-100，search 最多100字，handled 只用于 FOLLOW/QUIET/BIRTHDAY。")
    @GetMapping("/customers")
    public Map<String,Object> list(HttpServletRequest r,@RequestParam Filter filter,
            @RequestParam(defaultValue="") String owner,@RequestParam(defaultValue="") String search,
            @RequestParam(defaultValue="false") boolean handled,@RequestParam(defaultValue="0") int offset,
            @RequestParam(defaultValue="10") int limit){
        return service.list(Actor.current(r),filter,owner,search,handled,offset,limit);
    }

    /** ADMIN 获取本公司有效接收人及最近20批交接记录，无参数、版本或幂等键。失权403。 */
    @Operation(operationId="customerHandoffOptions",summary="管理员交接选项",description="仅 ADMIN，返回 people、history。")
    @GetMapping("/handoff")
    public Map<String,Object> options(HttpServletRequest r){return service.options(Actor.current(r));}

    /** ADMIN 按客户、类别、事件和版本切换处理状态；同键同参返回原版本回执，400/403/404/409。 */
    @Operation(operationId="setCustomerReminder",summary="处理或恢复客户提醒",description="仅 ADMIN。version 为列表 revision，occurrence 必须匹配。同键异参或过期409。")
    @PostMapping("/reminder")
    public Map<String,Object> reminder(HttpServletRequest r,@RequestBody Reminder body,@RequestHeader("Idempotency-Key") String key){
        return service.reminder(Actor.current(r),body,key);
    }

    /** ADMIN 传入原员工、接收人、原因及客户版本列表，返回批次ID与数量；同键同参重放，400/403/404/409 整批回滚。 */
    @Operation(operationId="handoffCustomers",summary="批量交接跟进负责人",description="仅 ADMIN。1-500 位未归档客户，原因1-200字，同键异参或过期409。")
    @PostMapping("/handoff")
    public Map<String,Object> handoff(HttpServletRequest r,@RequestBody Handoff body,@RequestHeader("Idempotency-Key") String key){
        return service.handoff(Actor.current(r),body,key);
    }
}
