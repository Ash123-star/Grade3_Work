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

    /** 管理账号按 version 局部更新 fields/title/startsOn/endsOn，返回当前草稿；未提供字段保留。
     * 非法400、未授权403、不存在404、旧版本409；已转待签409 CONTRACT_LOCKED；同版同值不产生新历史。 */
    @PutMapping @Operation(operationId="hr_update_initial_contract_draft")
    public Object update(HttpServletRequest r, @PathVariable String employee, @RequestBody Map<String,Object> body) {
        return drafts.update(Actor.current(r), employee, body);
    }

    /** 将填写完整的 DRAFT 锁定为 PENDING_SIGNATURE，生成同版本 DOCX/PDF 并返回附件 ID。
     * 仅有效管理员；version 必填，旧版本409、条款不完整400、已锁定409。
     * 生成或存储失败返回 5xx 且状态保持 DRAFT，记录 attempts/error；同版本可安全重试。 */
    @PostMapping("/submit") @Operation(operationId="hr_submit_contract_draft")
    public Object submit(HttpServletRequest r, @PathVariable String employee, @RequestBody Map<String,Object> body) {
        return drafts.submit(Actor.current(r), employee, body);
    }

    /** 待签合同确认签署并建立正式归档；signedOn、signedConfirmed=true 和本人新签署件 attachmentId 必填。可填核对后的 monthlySalary 并同步员工薪资。
     * version 必填，旧版本409、状态不符409、附件被占用400；同一合同只归档一次。 */
    @PostMapping("/sign") @Operation(operationId="hr_sign_contract_draft")
    public Object sign(HttpServletRequest r, @PathVariable String employee, @RequestBody Map<String,Object> body) {
        return drafts.sign(Actor.current(r), employee, body);
    }

    /** 已签合同终止；reason 必填≤500字，effectiveOn 可省略（上海今天）。
     * 仅有效管理员；version 必填，旧版本409、状态不符409；终止后到期提醒停止，历史归档保留。 */
    @PostMapping("/terminate") @Operation(operationId="hr_terminate_contract_draft")
    public Object terminate(HttpServletRequest r, @PathVariable String employee, @RequestBody Map<String,Object> body) {
        return drafts.terminate(Actor.current(r), employee, body);
    }
}
