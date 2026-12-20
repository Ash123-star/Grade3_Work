package cn.workpanel.module.customer.controller;

import cn.workpanel.core.Actor;
import cn.workpanel.module.customer.application.CustomerOperationsService;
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
    @Operation(operationId="customerOperationsOverview",summary="管理员客户经营统计",description="仅指定管理员的 Web 会话。本公司 counts、wallet（十进制字符串）、team，上海自然日。")
    @GetMapping
    public Map<String,Object> overview(HttpServletRequest r){return service.overview(Actor.current(r));}

    /** 指定 Web 管理员按会员名称或编号分页查询，返回 items/total，禁止任意客户钻取。400 筛选、403 失权；只读无版本或幂等键。 */
    @GetMapping("/members")
    public Map<String,Object> members(HttpServletRequest r,@RequestParam(defaultValue="") String search,
            @RequestParam(defaultValue="0") int offset,@RequestParam(defaultValue="10") int limit){
        return service.members(Actor.current(r),search,offset,limit);
    }

    /** 指定 Web 管理员只读会员期，不返回跟进内容。无版本或幂等键，400 分页、403 失权、404 非会员或跨公司。 */
    @Operation(operationId="customerMemberPeriods",summary="按开始日期倒序查看会员期与宴请使用状态")
    @GetMapping("/members/{customerId}/periods")
    public Map<String,Object> periods(HttpServletRequest r,@PathVariable String customerId,
            @RequestParam(defaultValue="0") int offset,@RequestParam(defaultValue="10") int limit){
        return service.periods(Actor.current(r),customerId,offset,limit);
    }
    /** 指定 Web 管理员只读客户兑现流水（兑现日期、金额、订单号、所属会员期），按日期倒序分页。只读无版本或幂等键，400 分页、403 失权、404 客户不存在或跨公司。 */
    @Operation(operationId="customerMemberRedemptions",summary="查看客户历史兑现明细")
    @GetMapping("/members/{customerId}/redemptions")
    public Map<String,Object> redemptions(HttpServletRequest r,@PathVariable String customerId,
            @RequestParam(defaultValue="0") int offset,@RequestParam(defaultValue="10") int limit){
        return service.redemptions(Actor.current(r),customerId,offset,limit);
    }
}
