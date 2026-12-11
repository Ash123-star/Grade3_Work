package cn.workpanel.module.organization.controller;

import cn.workpanel.core.Actor;
import cn.workpanel.module.organization.application.ContractGenerationService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

@RestController
@RequestMapping("/api/hr/employees/{employee}/contract-draft/generation")
public class ContractGenerationController {
    private final ContractGenerationService service;
    public ContractGenerationController(ContractGenerationService service){this.service=service;}
    /** 指定管理账号读取已保存version的生成状态；只读幂等；未授权403、历史版本不存在404。 */
    @io.swagger.v3.oas.annotations.Operation(operationId="hr_contract_generation_state")
    @GetMapping public Object get(HttpServletRequest r,@PathVariable String employee,@RequestParam int version){return service.get(Actor.current(r),employee,version);}
    /** 按version入持久化生成队列或重试失败任务；同版本不重复建任务，无额外幂等键；事务提交后后台生成。
     * 未完整合同允许标草稿生成，不改变签署状态；非法400、越权403、版本不存在404。 */
    @io.swagger.v3.oas.annotations.Operation(operationId="hr_contract_generate")
    @PostMapping public Object create(HttpServletRequest r,@PathVariable String employee,@RequestBody Map<String,Object> body){return service.enqueue(Actor.current(r),employee,body);}
    /** 实时校验指定管理账号，下载同version的docx/pdf；未完成409、不存在404、越权403；只读幂等且禁止缓存。 */
    @io.swagger.v3.oas.annotations.Operation(operationId="hr_contract_generated_download")
    @GetMapping("/{version}/{format}") public ResponseEntity<byte[]> download(HttpServletRequest r,@PathVariable String employee,@PathVariable int version,@PathVariable String format){
        var file=service.download(Actor.current(r),employee,version,format);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=\""+file.filename()+"\"")
            .contentType(MediaType.parseMediaType(format.equals("pdf")?"application/pdf":"application/vnd.openxmlformats-officedocument.wordprocessingml.document")).body(file.data());
    }
}
