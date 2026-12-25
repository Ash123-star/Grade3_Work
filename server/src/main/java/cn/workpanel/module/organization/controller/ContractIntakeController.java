package cn.workpanel.module.organization.controller;

import cn.workpanel.core.*;
import cn.workpanel.module.organization.application.ContractIntakeService;
import cn.workpanel.module.organization.application.ContractIntakeService.ItemError;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** v1 本公司在职已改密管理员；批次仅发起者可见，未登录401、无权403、不可见或过期404。 */
@RestController
@RequestMapping("/api/admin/console")
public class ContractIntakeController {
    private static final String BASE="/contracts/intake";
    private final ContractIntakeService service;
    public ContractIntakeController(ContractIntakeService service){this.service=service;}
    @ExceptionHandler(ItemError.class)
    public ResponseEntity<?> error(ItemError e,HttpServletRequest r){
        return ResponseEntity.status(e.status).body(Map.of("itemId",e.itemId,"fieldErrors",e.fieldErrors,"code",e.code,
            "message",e.getMessage(),"traceId",String.valueOf(r.getAttribute("traceId"))));
    }
    /** v1 指定 Web 管理员为本公司员工上传私有签署件 file（PDF、PNG、JPEG、WebP 或 DOCX，最多 10 MiB），返回 id、文件名、大小和摘要。
     * prefill=true 时附带有原文依据的 suggestedFields（签署日期、月薪），无法提取的值省略，解析服务不可用时仍返回已暂存文件。
     * 独立暂存，不切换合同；无版本、非幂等。404 员工不可见，413 超限，415/422 格式或解析失败。 */
    @PostMapping(value="/employees/{employeeId}/signed-originals",consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String,Object> signedOriginal(HttpServletRequest r,@PathVariable String employeeId,
            @RequestParam("file") MultipartFile file,@RequestParam(defaultValue="false") boolean prefill)throws IOException{
        return service.signedOriginal(Actor.current(r),employeeId,file,prefill);
    }
    /** 上传1至20个独立合同原件 files[]，限10MiB/份、50MiB/批；202返回批次与文件队列。无版本、非幂等；400/413/415/422。 */
    @PostMapping(value=BASE,consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Map<String,Object> intake(HttpServletRequest r,@RequestParam("files[]") List<MultipartFile> files)throws IOException{
        return service.upload(Actor.current(r),files);
    }
    /** v1 继续录入：本公司有效管理员本人最近20个未过期排队、解析或待审核批次摘要。无参、只读幂等、无需版本，401/403。 */
    @GetMapping(BASE)
    public ResponseEntity<List<Map<String,Object>>> unfinished(HttpServletRequest r){
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.unfinished(Actor.current(r)));
    }
    /** 按batchId返回逐文件进度、审核字段、忽略及失败原因；只读幂等，无请求版本。 */
    @GetMapping(BASE+"/{batchId}")
    public Map<String,Object> progress(HttpServletRequest r,@PathVariable String batchId){
        return service.report(Actor.current(r),batchId,true);
    }
    /** Bearer 鉴权，按batchId订阅已提交的文件/批次状态；只读无版本，可重连，断线可轮询。 */
    @GetMapping(value=BASE+"/{batchId}/events",produces=MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter events(HttpServletRequest r,@PathVariable String batchId){
        var a=Actor.current(r);service.report(a,batchId,false);
        var stream=new SseEmitter(65000L);
        var thread=Thread.startVirtualThread(()->{
            var seen=new HashMap<Object,Object>();
            try{
                for(int i=0;i<120;i++){
                    var report=service.report(a,batchId,false);
                    for(Object raw:(List<?>)report.get("files"))if(raw instanceof Map<?,?> file){
                        var status=file.get("status");
                        if(!status.equals(seen.put(file.get("itemId"),status)))
                            stream.send(SseEmitter.event().name(Set.of("QUEUED","PARSING").contains(status)?"item_progress":"item_done")
                                .data(Map.of("itemId",file.get("itemId"),"status",status)));
                    }
                    if(!Set.of("QUEUED","PARSING").contains(report.get("status"))){
                        stream.send(SseEmitter.event().name("batch_done").data(Map.of("status",report.get("status"))));break;
                    }
                    if(i%20==19)stream.send(SseEmitter.event().comment("progress"));
                    Thread.sleep(500);
                }
                stream.complete();
            }catch(Exception ignored){stream.complete();}
        });
        stream.onCompletion(thread::interrupt);
        return stream;
    }
    /** v1 指定 Web 管理员按本人未过期批次与项目 ID 下载核对原件。只读幂等，无版本；403 失权、404 不可见、502 校验失败。 */
    @GetMapping(BASE+"/{batchId}/items/{itemId}/original")
    public ResponseEntity<byte[]> original(HttpServletRequest request,@PathVariable String batchId,@PathVariable String itemId){
        var file=service.original(Actor.current(request),batchId,itemId);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_OCTET_STREAM)
            .header("X-Content-Type-Options","nosniff").header(HttpHeaders.CONTENT_DISPOSITION,
                ContentDisposition.attachment().filename(Db.str(file,"filename"),java.nio.charset.StandardCharsets.UTF_8).build().toString())
            .body((byte[])file.get("data"));
    }
    /** 按batchId、items[].itemId/version 及核对字段原子开户或关联、归档，返回员工和合同ID。可提交核对后的 signedOn 和 monthlySalary，省略时沿用识别值。必传Idempotency-Key；400字段、409版本/重复字段冲突。 */
    @PostMapping(BASE+"/{batchId}/commit")
    public Map<String,Object> commit(HttpServletRequest r,@PathVariable String batchId,@RequestBody Map<String,Object> body,
        @RequestHeader("Idempotency-Key") String key){
        return service.commit(Actor.current(r),batchId,body,key);
    }
    /** employeeId 查询本司脱敏员工、职责及版本和文件元数据；只读幂等，无请求版本。 */
    @GetMapping("/employees/{employeeId}/archive")
    public Map<String,Object> archive(HttpServletRequest r,@PathVariable String employeeId){
        return service.archive(Actor.current(r),employeeId);
    }
}
