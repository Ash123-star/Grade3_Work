package cn.workpanel.module.commerce.controller;

import cn.workpanel.core.Actor;
import cn.workpanel.module.commerce.application.MemberOrderSheetService;
import cn.workpanel.module.commerce.domain.MemberOrderSheet;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/commerce/imports/member-orders")
public class MemberOrderSheetController {
    private final MemberOrderSheetService sheets;
    public MemberOrderSheetController(MemberOrderSheetService sheets){this.sheets=sheets;}
    /** 指定 Web 管理员下载空白原表，format=xlsx/csv；只读、无版本或幂等键，格式400、权限403。 */
    @GetMapping("/template")
    public ResponseEntity<byte[]> memberOrderSourceTemplate(HttpServletRequest request,@RequestParam(defaultValue="xlsx") String format){
        var file=sheets.template(Actor.current(request),format);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.parseMediaType(file.contentType()))
            .header(HttpHeaders.CONTENT_DISPOSITION,ContentDisposition.attachment().filename(file.filename(),StandardCharsets.UTF_8).build().toString()).body(file.bytes());
    }
    /** 指定 Web 管理员上传 file 读取原表，返回来源行、同单归组及问题，不创建客户/订单/额度。
     * 重发不产生业务副作用，无版本；缺列/公式400、权限403、超限413。 */
    @PostMapping(value="/preview",consumes=MediaType.MULTIPART_FORM_DATA_VALUE,produces=MediaType.APPLICATION_JSON_VALUE)
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode="200",description="只读原表核对结果",useReturnTypeSchema=true)
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode="413",description="文件超过 1 MiB")
    public ResponseEntity<MemberOrderSheet.Preview> previewMemberOrderSource(HttpServletRequest request,@RequestPart("file") MultipartFile file)throws IOException{
        try(var stream=file.getInputStream()){
            var preview=sheets.preview(Actor.current(request),file.getOriginalFilename(),stream.readNBytes(1024*1024+1));
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(preview);
        }
    }
}
