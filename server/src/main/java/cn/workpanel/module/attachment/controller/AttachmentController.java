package cn.workpanel.module.attachment.controller;
import cn.workpanel.core.*;
import cn.workpanel.module.memory.application.*;
import cn.workpanel.module.memory.infrastructure.*;

import cn.workpanel.*;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import java.util.*;

@RestController
@RequestMapping("/api/attachments")
/** 附件接口。文件存储在后端受控存储中，下载始终重新执行对象授权。 */
public class AttachmentController {
    final cn.workpanel.module.attachment.application.AttachmentApplicationService service;
    final cn.workpanel.module.attachment.application.AttachmentPreviewService previews;
    public AttachmentController(cn.workpanel.module.attachment.application.AttachmentApplicationService service,
                                cn.workpanel.module.attachment.application.AttachmentPreviewService previews) {
        this.service=service;this.previews=previews;
    }
    /** 上传私有附件。v1登录接口；file为1字节至10MB，purpose可省略或AI_WORK。
     * AI用途校验签名/扩展名，400超限或用途无效、415不支持/伪装格式；深度解析错误在检查结果返回。
     * 上传每次产生新ID，不改变业务对象、不承诺请求幂等；后续办事命令使用幂等键。
     */
    @PostMapping(consumes="multipart/form-data") public Map<String,Object> upload(HttpServletRequest r,@RequestParam MultipartFile file,@RequestParam(defaultValue="") String purpose) throws java.io.IOException {
        return service.upload(cn.workpanel.module.review.api.ReviewActors.context(Actor.current(r)),file,purpose);
    }
    /** 下载附件。客户跟进附件必须有当前跟进权限（撤权404，包括上传者）；其他附件沿用原权限。读取前后重新鉴权，不缓存、不提供公开URL。 */
    @GetMapping("/{id}") public ResponseEntity<byte[]> download(HttpServletRequest r,@PathVariable String id) {
        if(!Boolean.TRUE.equals(r.getAttribute("webAdmin"))) service.requireNonContract(id);
        var f=service.read(Actor.current(r),id);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_OCTET_STREAM).header("X-Content-Type-Options","nosniff").header(HttpHeaders.CONTENT_DISPOSITION,ContentDisposition.attachment().filename(Db.str(f,"filename"),java.nio.charset.StandardCharsets.UTF_8).build().toString()).body((byte[])f.get("data"));
    }
    /** 应用内只读预览。复用附件读取权限和撤权校验；图片/PDF 返回渲染页，Word/Excel 返回有界结构，不改变文件内容。 */
    @GetMapping("/{id}/preview") public Map<String,Object> preview(HttpServletRequest r,@PathVariable String id) {
        if(!Boolean.TRUE.equals(r.getAttribute("webAdmin"))) service.requireNonContract(id);
        return previews.preview(Actor.current(r),id);
    }
}
