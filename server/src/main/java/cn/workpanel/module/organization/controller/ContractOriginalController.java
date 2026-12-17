package cn.workpanel.module.organization.controller;

import cn.workpanel.core.Actor;
import cn.workpanel.core.ApiError;
import cn.workpanel.core.Db;
import cn.workpanel.module.organization.application.HrService;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/hr/contracts")
public class ContractOriginalController {
    private final HrService service;
    public ContractOriginalController(HrService service) { this.service=service; }

    /** v1 指定 Web 管理员按合同 ID 和版本下载 PDF；只读幂等，无写入版本。403 失权，404 缺件，502 校验失败。 */
    @GetMapping("/{id}/versions/{version}/pdf")
    public ResponseEntity<byte[]> pdf(HttpServletRequest request,@PathVariable String id,@PathVariable int version){
        return respond(service.original(Actor.current(request),id,version,true),false);
    }
    /** v1 指定 Web 管理员按合同 ID 和版本读取该版原件；preview=true 内联查看 PDF。
     * 只读幂等，无写入版本或幂等键。403 失权、404 无原件、415 尚无 PDF、502 文件校验失败。 */
    @GetMapping("/{id}/versions/{version}/original")
    public ResponseEntity<byte[]> original(HttpServletRequest request,@PathVariable String id,
            @PathVariable int version,@RequestParam(defaultValue="false") boolean preview) {
        return respond(service.original(Actor.current(request),id,version,preview),preview);
    }
    private ResponseEntity<byte[]> respond(java.util.Map<String,Object> file,boolean preview){
        boolean pdf="application/pdf".equals(file.get("content_type"));
        if(preview && !pdf)throw new ApiError(415,"PDF_UNAVAILABLE","此版本暂无 PDF，请下载原件");
        var disposition=preview?ContentDisposition.inline():ContentDisposition.attachment();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
            .contentType(pdf?MediaType.APPLICATION_PDF:MediaType.APPLICATION_OCTET_STREAM)
            .header("X-Content-Type-Options","nosniff")
            .header(HttpHeaders.CONTENT_DISPOSITION,disposition.filename(Db.str(file,"filename"),StandardCharsets.UTF_8).build().toString())
            .body((byte[])file.get("data"));
    }
}
