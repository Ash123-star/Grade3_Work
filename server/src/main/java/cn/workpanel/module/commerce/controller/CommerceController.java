package cn.workpanel.module.commerce.controller;

import cn.workpanel.core.Actor;
import cn.workpanel.module.commerce.application.CommerceService;
import cn.workpanel.module.commerce.application.CommerceService.OrderFilter;
import cn.workpanel.module.commerce.domain.CommerceImport.OrderStatus;
import cn.workpanel.module.commerce.domain.CommerceImportRejected;
import cn.workpanel.module.commerce.dto.CommerceViews.ImportFailure;
import cn.workpanel.module.commerce.dto.CommerceViews.ImportReceipt;
import cn.workpanel.module.commerce.dto.CommerceViews.MemberView;
import cn.workpanel.module.commerce.dto.CommerceViews.OrderView;
import cn.workpanel.module.commerce.dto.CommerceViews.Overview;
import cn.workpanel.shared.api.ApiContracts.ErrorResponse;
import cn.workpanel.shared.api.ApiContracts.PageResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.BindException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

import java.io.IOException;
import java.time.LocalDate;

@RestController
@RequestMapping(value = "/api/commerce", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "commerce", description = "二期商城文件导入与经营概览")
public class CommerceController {
    private final CommerceService commerce;
    private final cn.workpanel.module.commerce.application.CommerceSpreadsheetService sheets;
    private final cn.workpanel.module.commerce.application.CommerceExportService exports;

    public CommerceController(CommerceService commerce, cn.workpanel.module.commerce.application.CommerceExportService exports,cn.workpanel.module.commerce.application.CommerceSpreadsheetService sheets) {
        this.commerce = commerce;
        this.sheets=sheets;
        this.exports = exports;
    }
    /** 在职已改密管理员下载标准订单模板；format=xlsx/csv，只读无版本号，权限不足403。 */
    @GetMapping(value={"/imports/template","/imports/orders/template"},produces=MediaType.APPLICATION_OCTET_STREAM_VALUE)
    public ResponseEntity<byte[]> orderTemplate(HttpServletRequest r,@RequestParam(defaultValue="xlsx") String format){
        var file=sheets.template(Actor.current(r),format);return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.parseMediaType(file.contentType()))
            .header("Content-Disposition",org.springframework.http.ContentDisposition.attachment().filename(file.filename(),java.nio.charset.StandardCharsets.UTF_8).build().toString()).body(file.bytes());
    }
    /** 管理员上传订单表预检，不写订单；返回行号、分类与计数。每次生成独立预览，格式400，超限413。 */
    @PostMapping(value={"/imports/sheets/preview","/imports/orders/preview"},consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<java.util.Map<String,Object>> previewOrders(HttpServletRequest r,@RequestPart("file") MultipartFile file)throws IOException{
        try(var stream=file.getInputStream()){return uncached(sheets.preview(Actor.current(r),file.getOriginalFilename(),stream.readNBytes(5*1024*1024+1)));}
    }
    /** 指定原上传管理员在30分钟内确认；skipInvalid 与幂等键必填，无版本，返回回执，空批400、跨人404、过期/幂等冲突409。 */
    @PostMapping({"/imports/sheets/{id}/confirm","/imports/orders/{id}/confirm"}) public ResponseEntity<java.util.Map<String,Object>> confirmOrders(HttpServletRequest r,@PathVariable String id,@RequestHeader("Idempotency-Key") String key,@RequestBody java.util.Map<String,Object> body){
        return uncached(sheets.confirm(Actor.current(r),id,key,body));
    }
    /** 指定管理员按自己的预检编号导出问题行，format=xlsx/csv。只读无版本、无幂等键，400格式、403无权、404不可见。 */
    @GetMapping(value="/imports/sheets/{id}/skipped-export",produces=MediaType.APPLICATION_OCTET_STREAM_VALUE)
    public ResponseEntity<byte[]> skippedOrders(HttpServletRequest r,@PathVariable String id,@RequestParam(defaultValue="xlsx") String format){
        var file=sheets.export(Actor.current(r),id,format);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.parseMediaType(file.contentType()))
            .header("Content-Disposition",org.springframework.http.ContentDisposition.attachment().filename(file.filename(),java.nio.charset.StandardCharsets.UTF_8).build().toString()).body(file.bytes());
    }

    /** 当前公司 ACTIVE ADMIN 上传 JSON。文件指纹幂等，sourceUpdatedAt 为源版本，错误定位到记录。 */
    @Operation(operationId = "importCommerceFile", summary = "导入商城文件",
            description = "已改初始密码的在职管理员专用。multipart 字段 file，UTF-8 JSON，最多 1 MiB、500 条。"
                    + "相同文件返回原回执，源更新时间防旧快照覆盖。只提交全部通过校验的批次。")
    @ApiResponse(responseCode = "200", description = "导入回执或相同文件的原回执",
            content = @Content(schema = @Schema(implementation = ImportReceipt.class)))
    @ApiResponse(responseCode = "400", description = "文件或记录无效",
            content = @Content(schema = @Schema(implementation = ImportFailure.class)))
    @ApiResponse(responseCode = "403", description = "无商城权限")
    @ApiResponse(responseCode = "409", description = "源版本或订单身份冲突",
            content = @Content(schema = @Schema(implementation = ImportFailure.class)))
    @ApiResponse(responseCode = "413", description = "文件超过限制",
            content = @Content(schema = @Schema(implementation = ImportFailure.class)))
    @PostMapping(value = "/imports", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ImportReceipt> importFile(HttpServletRequest request, @RequestPart("file") MultipartFile file) {
        try (var stream = file.getInputStream()) {
            return uncached(commerce.importFile(Actor.current(request), stream));
        } catch (IOException e) {
            throw CommerceImportRejected.invalid("file", null, null, "无法读取导入文件");
        }
    }

    /** 当前公司 ACTIVE ADMIN 查询导入凭据。不存在或跨公司返回 404。只读。 */
    @Operation(operationId = "getCommerceImport", summary = "回查商城导入凭据",
            description = "返回本公司批次的时间、文件指纹、处理计数。只读，无版本或幂等键参数。")
    @ApiResponse(responseCode = "200", description = "导入来源", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "404", description = "批次不可见或不存在")
    @GetMapping("/imports/{id}")
    public ResponseEntity<ImportReceipt> getImport(HttpServletRequest request, @PathVariable String id) {
        return uncached(commerce.receipt(Actor.current(request), id));
    }

    /** 当前公司 ACTIVE ADMIN 查询精确金额分组。与订单列表共用过滤条件。只读。 */
    @Operation(operationId = "getCommerceOverview", summary = "查询商城经营概览",
            description = "按下单日及筛选范围，分订单状态和币种返回原始金额与条数。金额使用十进制字符串。"
                    + "客户或会员只能选一个。无版本或幂等键参数。")
    @ApiResponse(responseCode = "200", description = "订单金额分组和订单总数", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "400", description = "查询参数无效")
    @ApiResponse(responseCode = "403", description = "无商城权限")
    @ApiResponse(responseCode = "404", description = "客户不可见或不存在")
    @GetMapping("/overview")
    public ResponseEntity<Overview> overview(HttpServletRequest request, @ParameterObject OrderParameters params) {
        return uncached(commerce.overview(Actor.current(request), params.filter()));
    }

    /** 当前公司 ACTIVE ADMIN 查询订单；FOUNDER仅能指定customerId回查关联订单。游标为偏移，末页为空。只读。 */
    @Operation(operationId = "listCommerceOrders", summary = "分页查询商城订单",
            description = "ADMIN与概览共用筛选；FOUNDER必须指定本公司customerId且不能使用externalMemberId。其他角色403、跨公司客户404。每条订单返回原始金额、导入凭据及文件行。无版本或幂等键参数。")
    @ApiResponse(responseCode = "200", description = "商城订单分页", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "400", description = "查询参数无效")
    @ApiResponse(responseCode = "403", description = "无商城权限")
    @ApiResponse(responseCode = "404", description = "客户不可见或不存在")
    @GetMapping("/orders")
    public ResponseEntity<PageResponse<OrderView>> orders(
            HttpServletRequest request, @ParameterObject OrderParameters params,
            @RequestParam(defaultValue = "0") int cursor, @RequestParam(defaultValue = "20") int limit) {
        return uncached(commerce.orders(Actor.current(request), params.filter(), cursor, limit));
    }

    /** 当前公司在职ADMIN导出与订单列表相同筛选的全部订单，最多2000条，format=xlsx/csv。
     * 原始金额按币种保留，不代表实收或退款额；无版本/幂等参数。无权限403，条件/超限400。
     */
    @GetMapping(value="/orders/export",produces=MediaType.APPLICATION_OCTET_STREAM_VALUE)
    public ResponseEntity<byte[]> export(HttpServletRequest request,@ParameterObject OrderParameters params,@RequestParam(defaultValue="xlsx") String format) {
        var file=exports.export(Actor.current(request),params.filter(),format);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.parseMediaType(file.contentType()))
            .header(org.springframework.http.HttpHeaders.CONTENT_DISPOSITION,org.springframework.http.ContentDisposition.attachment().filename(file.filename(),java.nio.charset.StandardCharsets.UTF_8).build().toString()).body(file.bytes());
    }

    /** 当前公司 ACTIVE ADMIN 分页读取外部商城会员。未绑定客户返回空页。只读。 */
    @Operation(operationId = "listCommerceMembers", summary = "分页查询商城会员",
            description = "仅返回已通过稳定会员编号关联本公司客户的非占位商城会员，包含customerId/customerName；未绑定的导入记录不计入总数。按外部会员 ID 或统一客户 ID 精确筛选。无版本或幂等键参数。")
    @ApiResponse(responseCode = "200", description = "商城会员分页", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "400", description = "查询参数无效")
    @ApiResponse(responseCode = "403", description = "无商城权限")
    @ApiResponse(responseCode = "404", description = "客户不可见或不存在")
    @GetMapping("/members")
    public ResponseEntity<PageResponse<MemberView>> members(HttpServletRequest request,
            @RequestParam(required = false) String customerId, @RequestParam(required = false) String externalMemberId,
            @RequestParam(defaultValue = "0") int cursor, @RequestParam(defaultValue = "20") int limit) {
        return uncached(commerce.members(Actor.current(request), customerId, externalMemberId, cursor, limit));
    }

    @ExceptionHandler(CommerceImportRejected.class)
    ResponseEntity<ImportFailure> importFailure(CommerceImportRejected error, HttpServletRequest request) {
        return ResponseEntity.status(error.status).cacheControl(CacheControl.noStore())
                .body(new ImportFailure(error.code, error.getMessage(), String.valueOf(request.getAttribute("traceId")),
                        error.section, error.row, error.field));
    }

    @ExceptionHandler(MissingServletRequestPartException.class)
    ResponseEntity<ImportFailure> missingFile(HttpServletRequest request) {
        return importFailure(CommerceImportRejected.invalid("file", null, null, "请选择商城导入文件"), request);
    }

    @ExceptionHandler(BindException.class)
    ResponseEntity<ErrorResponse> invalidFilter(HttpServletRequest request) {
        return ResponseEntity.badRequest().cacheControl(CacheControl.noStore())
                .body(new ErrorResponse("INVALID_COMMERCE_FILTER", "日期或订单状态格式无效",
                        String.valueOf(request.getAttribute("traceId"))));
    }

    public record OrderParameters(
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            String customerId, String externalMemberId, String externalOrderId, OrderStatus status, String currency,String importId) {
        OrderFilter filter() {
            return new OrderFilter(from, to, customerId, externalMemberId, externalOrderId, status, currency,importId);
        }
    }

    private static <T> ResponseEntity<T> uncached(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
