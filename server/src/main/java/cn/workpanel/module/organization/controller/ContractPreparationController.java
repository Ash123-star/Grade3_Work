package cn.workpanel.module.organization.controller;

import cn.workpanel.core.Actor;
import cn.workpanel.module.organization.application.ContractDraftService;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/hr/contracts")
public class ContractPreparationController {
    private final ContractDraftService service;

    public ContractPreparationController(ContractDraftService service) {
        this.service = service;
    }

    /** v1 指定 Web 管理员下载当前生效的空白劳动合同 DOCX（优先企业已上传的私有 OSS 正式模板，未配置时回退通用示范文本）。 */
    @GetMapping("/template")
    public ResponseEntity<byte[]> template(HttpServletRequest r) {
        var file = service.templateFile(Actor.current(r));
        return download(file.bytes(), file.filename(), "application/vnd.openxmlformats-officedocument.wordprocessingml.document", file.version(), null);
    }

    /** v1 指定 Web 管理员上传 file（DOCX，至多 10 MiB），可附 sourceNote（至多 500 字）。
     * 返回 id、attachmentId、templateVersion、sourceNote；无前置版本或幂等键，重复上传仍新增历史及审计记录。
     * 400 格式或说明无效，403 失权，413 超限，503 存储不可用。 */
    @PostMapping(value = "/template", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, Object> uploadTemplate(
        HttpServletRequest r,
        @RequestPart("file") MultipartFile file,
        @RequestParam(defaultValue = "") String sourceNote
    ) throws IOException {
        return service.uploadTemplate(Actor.current(r), file.getOriginalFilename(), file.getBytes(), sourceNote);
    }

    /** v1 指定 Web 管理员提交 title/startsOn/endsOn/fields 生成同源待签 DOCX 和 PDF 压缩包，存入私有 OSS 24h 并返回 X-Generated-File-Id。
     * 不开账号、不归档，无版本及幂等键；400 字段错误、403 失权、502 生成失败。 */
    @PostMapping("/prepare")
    public ResponseEntity<byte[]> prepare(HttpServletRequest r, @RequestBody Map<String, Object> body) {
        var pack = service.preparePackage(Actor.current(r), body);
        return download(pack.bytes(), "unsigned.zip", "application/zip", pack.version(), pack.id());
    }

    private static ResponseEntity<byte[]> download(byte[] bytes, String name, String type, String templateVersion, String generatedId) {
        var builder = ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .header("X-Content-Type-Options", "nosniff")
            .contentType(MediaType.parseMediaType(type))
            .header("X-Template-Version", templateVersion)
            .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(name, StandardCharsets.UTF_8).build().toString());
        if (generatedId != null && !generatedId.isBlank()) {
            builder.header("X-Generated-File-Id", generatedId);
        }
        return builder.body(bytes);
    }
}
