package cn.workpanel.module.customer.controller;
import cn.workpanel.core.*;
import cn.workpanel.module.memory.application.*;
import cn.workpanel.module.memory.infrastructure.*;

import cn.workpanel.*;
import cn.workpanel.module.customer.application.CustomerTransferService;
import cn.workpanel.shared.application.SpreadsheetFiles;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/** 客户基础资料交换；服务端重新校验当前身份和公司范围，文件不生成公开链接。 */
@RestController
@RequestMapping("/api/customers")
public class CustomerTransferController {
    private final CustomerTransferService service;
    public CustomerTransferController(CustomerTransferService service){this.service=service;}

    /** 在职创始人下载扩展版 Excel 模板；只读，无版本/幂等参数；无权限403。 */
    @Operation(summary="下载客户导入模板",description="仅FOUNDER。下载扩展字段Excel模板；预检仍接受旧六列模板。")
    @GetMapping("/imports/template") public ResponseEntity<byte[]> template(HttpServletRequest r){return download(service.template(Actor.current(r)));}

    /** 创始人上传file，CSV/XLSX至多1MiB/500行；预览不创建客户，返回逐行状态及1小时批次。
     * 文件格式/内容错误400，超限413，无权限403；无版本/幂等参数。
     */
    @PostMapping(value="/imports/preview",consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<Map<String,Object>> preview(HttpServletRequest r,@RequestPart("file") MultipartFile file) throws IOException {
        if(file.getSize()>1048576)throw new ApiError(413,"IMPORT_TOO_LARGE","文件不能超过1MB");
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.preview(Actor.current(r),file.getOriginalFilename()==null?"客户.csv":file.getOriginalFilename(),file.getBytes()));
    }

    public record Confirmation(boolean skipInvalid){}
    /** 创建预览的创始人确认；skipInvalid显式允许跳过错误行。必填Idempotency-Key，重复批次返回原回执。
     * 重复资料不覆盖；跨公司/他人批次404，过期409，无权限403，未确认错误行400。原子提交，无版本参数。
     */
    @PostMapping("/imports/{id}/confirm") public Map<String,Object> confirm(HttpServletRequest r,@PathVariable String id,@RequestHeader("Idempotency-Key") String key,@RequestBody Confirmation body){return service.confirm(Actor.current(r),id,body.skipInvalid(),key);}

    /** v1 创始人按批次 id 下载已归档或有效预览期的 CSV/XLSX 原表；幂等只读，无版本要求。
     * 403 失权，404 跨公司、未归档或预览已失效，503 存储不可用。 */
    @GetMapping("/imports/{id}/file") public ResponseEntity<byte[]> importArchive(HttpServletRequest r,@PathVariable String id){return download(service.archiveFile(Actor.current(r),id),null);}

    /** 当前在职用户导出可见档案字段，未授权字段留空；筛选同客户目录，format=xlsx/csv。
     * 全部筛选结果最多2000行，超限/参数错误400；无权限403。只读，无版本/幂等参数。
     */
    @Operation(summary="按客户目录筛选导出",description="ACTIVE且已改密；未授权字段留空。最多2000行，xlsx或csv。",
        parameters={
            @Parameter(name="lifecycleStage",in=ParameterIn.QUERY,schema=@Schema(type="string")),
            @Parameter(name="source",in=ParameterIn.QUERY,schema=@Schema(type="string")),
            @Parameter(name="tag",in=ParameterIn.QUERY,schema=@Schema(type="string")),
            @Parameter(name="ownerId",in=ParameterIn.QUERY,description="仅创始人可用",schema=@Schema(type="string")),
            @Parameter(name="status",in=ParameterIn.QUERY,schema=@Schema(type="string",allowableValues={"ACTIVE","ARCHIVED"})),
            @Parameter(name="silentDays",in=ParameterIn.QUERY,description="未跟进天数",schema=@Schema(type="integer",minimum="1",maximum="9999")),
            @Parameter(name="sort",in=ParameterIn.QUERY,schema=@Schema(type="string",allowableValues={"updatedAt","lastFollowUpAt"}))})
    @GetMapping("/export") public ResponseEntity<byte[]> export(HttpServletRequest r,@RequestParam(defaultValue="") String search,@RequestParam(defaultValue="") String kind,@RequestParam(defaultValue="xlsx") String format){
        CustomerController.query(r,"search","kind","format","lifecycleStage","source","tag","ownerId","status","silentDays","sort");
        var exported=service.exportStored(Actor.current(r),search,kind,format,CustomerController.filters(r));
        return download(exported.file(),exported.id());
    }

    public static ResponseEntity<byte[]> download(SpreadsheetFiles.File file){return download(file,null);}
    public static ResponseEntity<byte[]> download(SpreadsheetFiles.File file,String generatedFileId){
        var builder=ResponseEntity.ok().cacheControl(CacheControl.noStore()).header("X-Content-Type-Options","nosniff")
            .contentType(MediaType.parseMediaType(file.contentType()))
            .header(HttpHeaders.CONTENT_DISPOSITION,ContentDisposition.attachment().filename(file.filename(),StandardCharsets.UTF_8).build().toString());
        if(generatedFileId!=null&&!generatedFileId.isBlank())builder.header("X-Generated-File-Id",generatedFileId);
        return builder.body(file.bytes());
    }
}
