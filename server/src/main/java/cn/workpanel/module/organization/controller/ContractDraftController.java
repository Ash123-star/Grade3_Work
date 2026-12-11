package cn.workpanel.module.organization.controller;

import cn.workpanel.core.Actor;
import cn.workpanel.module.organization.application.ContractDraftService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/hr/employees/{employee}/contract-draft")
public class ContractDraftController {
    private final ContractDraftService drafts;
    public ContractDraftController(ContractDraftService drafts) { this.drafts = drafts; }

    /** 管理账号按员工 ID 幂等读取本公司初始草稿及其模板/数据版本；未授权403、无草稿404。 */
    @GetMapping @Operation(operationId="hr_initial_contract_draft")
    public Object get(HttpServletRequest r, @PathVariable String employee) {
        return drafts.get(Actor.current(r), employee);
    }

    /** 管理账号按 version 局部更新 fields，返回当前草稿；未提供字段保留，空串可清空。
     * 非法400、未授权403、不存在404、旧版本409；同版同值不产生新历史，不归档、不签署。 */
    @PutMapping @Operation(operationId="hr_update_initial_contract_draft")
    public Object update(HttpServletRequest r, @PathVariable String employee, @RequestBody Map<String,Object> body) {
        return drafts.update(Actor.current(r), employee, body);
    }
    /** 指定管理账号按version改变合同状态；待签须完整条款及结构化期限，签署须独立附件和人工确认日期。
     * reason必填，无幂等键，以version防重复；非法400、越权403、旧版本/非法转换409。已签不得覆盖，newAgreement显式新建修订草稿并保留旧归档。 */
    @io.swagger.v3.oas.annotations.Operation(operationId="hr_contract_change_status")
    @PostMapping("/status") public Object status(HttpServletRequest r,@PathVariable String employee,@RequestBody Map<String,Object> body){
        return drafts.transition(Actor.current(r),employee,body);
    }
}
