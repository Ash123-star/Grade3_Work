package cn.workpanel.module.organization.controller;

import cn.workpanel.core.Actor;
import cn.workpanel.module.organization.application.ContractDraftService;
import cn.workpanel.module.organization.application.PoiPdfContractDocumentGenerator;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/hr/contracts")
public class ContractPreparationController {
    private final ContractDraftService service;
    public ContractPreparationController(ContractDraftService service){this.service=service;}

    /** v1 指定 Web 管理员下载空白通用 DOCX。无参数，只读幂等，无写入版本，403 失权。 */
    @GetMapping("/template")
    public ResponseEntity<byte[]> template(HttpServletRequest r){
        return download(service.template(Actor.current(r)),"contract.docx","application/vnd.openxmlformats-officedocument.wordprocessingml.document");
    }
    /** v1 指定 Web 管理员提交 title/startsOn/endsOn/fields 生成同源待签 DOCX 和 PDF 压缩包。
     * 不开账号、不归档，无版本及幂等键；400 字段错误、403 失权、502 生成失败。 */
    @PostMapping("/prepare")
    public ResponseEntity<byte[]> prepare(HttpServletRequest r,@RequestBody Map<String,Object> body){
        return download(service.prepare(Actor.current(r),body),"unsigned.zip","application/zip");
    }
    private static ResponseEntity<byte[]> download(byte[] bytes,String name,String type){
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.parseMediaType(type))
            .header("X-Template-Version",PoiPdfContractDocumentGenerator.TEMPLATE_VERSION)
            .header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename="+name).body(bytes);
    }
}
