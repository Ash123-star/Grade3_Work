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
    /** 有效 Web 管理员下载空白原表，format=xlsx；只读、无版本或幂等键，格式400、权限403。 */
    @GetMapping("/template")
    public ResponseEntity<byte[]> memberOrderSourceTemplate(HttpServletRequest request,@RequestParam(defaultValue="xlsx") String format){
        var file=sheets.template(Actor.current(request),format);
        return ResponseEntity.ok().header("X-Import-State","PREVIEW_ONLY").cacheControl(CacheControl.noStore()).contentType(MediaType.parseMediaType(file.contentType()))
            .header(HttpHeaders.CONTENT_DISPOSITION,ContentDisposition.attachment().filename(file.filename(),StandardCharsets.UTF_8).build().toString()).body(file.bytes());
    }
    /** 指定 Web 管理员上传 file，另传 previousFile 时按订单编号对比两次导出，返回来源行、同单归组及问题，不创建客户/订单/额度。
     * 重发不产生业务副作用，无版本；缺列/公式400、权限403、超限413。 */
    @PostMapping(value="/preview",consumes=MediaType.MULTIPART_FORM_DATA_VALUE,produces=MediaType.APPLICATION_JSON_VALUE)
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode="200",description="只读原表核对结果",useReturnTypeSchema=true)
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode="413",description="文件超过 1 MiB")
    public ResponseEntity<MemberOrderSheet.Preview> previewMemberOrderSource(HttpServletRequest request,
            @RequestPart("file") MultipartFile file,@RequestPart(value="previousFile",required=false) MultipartFile previous)throws IOException{
            var preview=sheets.preview(Actor.current(request),file.getOriginalFilename(),read(file),
                previous==null?null:previous.getOriginalFilename(),previous==null?null:read(previous));
            return ResponseEntity.ok().header("X-Import-State","PREVIEW_ONLY").cacheControl(CacheControl.noStore()).body(preview);
    }
    /** 指定 Web 管理员提交原 file 和 previewToken（预检版本），Idempotency-Key 必填。
     * 返回批次、开通、续期、跳过及扣减合计。400 输入错误，403 失权，409 预检过期或重试内容改变，413 文件超限。 */
    @PostMapping(value="/confirm",consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    @io.swagger.v3.oas.annotations.Operation(operationId="confirmMemberOrders",summary="确认会员期与中奖兑现")
    public ResponseEntity<java.util.Map<String,Object>> confirm(HttpServletRequest request,
            @RequestPart("file") MultipartFile file,@RequestPart("previewToken") String previewToken,
            @RequestHeader("Idempotency-Key") String key)throws IOException{
        var receipt=sheets.confirm(Actor.current(request),file.getOriginalFilename(),read(file),previewToken,key);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(receipt);
    }
    /** v1 指定 Web 管理员按 batchId 下载已确认归档的 XLSX 原表；幂等只读，无版本要求。
     * 403 失权，404 批次不存在或无归档原件，503 存储不可用。 */
    @GetMapping("/batches/{batchId}/file")
    public ResponseEntity<byte[]> archive(HttpServletRequest request,@PathVariable String batchId){
        var file=sheets.archiveFile(Actor.current(request),batchId);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header("X-Content-Type-Options","nosniff")
            .contentType(MediaType.parseMediaType(file.contentType()))
            .header(HttpHeaders.CONTENT_DISPOSITION,ContentDisposition.attachment().filename(file.filename(),StandardCharsets.UTF_8).build().toString())
            .body(file.bytes());
    }
    private static byte[] read(MultipartFile file)throws IOException{
        if(file.getSize()>1024*1024)throw new cn.workpanel.core.ApiError(413,"COMMERCE_FILE_TOO_LARGE","每份文件上限为1 MiB");
        try(var stream=file.getInputStream()){return stream.readNBytes(1024*1024+1);}
    }
}
