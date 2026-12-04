package cn.workpanel.module.delivery.controller;

import cn.workpanel.core.Actor;
import cn.workpanel.module.delivery.application.ActivityService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

@RestController
@RequestMapping("/api/offline-activities")
public class OfflineActivityController {
    private final ActivityService activities;
    public OfflineActivityController(ActivityService activities){this.activities=activities;}
    /** 同公司在职 ADMIN/FOUNDER 按类型、状态、关键词分页；非法筛选400，越权403，无版本或幂等键。 */
    @GetMapping
    public Map<String,Object> list(HttpServletRequest r,@RequestParam(defaultValue="ACTIVE") String status,
        @RequestParam(defaultValue="") String kind,@RequestParam(defaultValue="") String search,
        @RequestParam(defaultValue="0") int cursor,@RequestParam(defaultValue="20") int limit){
        return activities.list(Actor.current(r),status,kind,search,cursor,limit);
    }
    /** ADMIN 新建活动并返回档案，版本从1起；需幂等键，字段错误400、重复409。 */
    @PostMapping @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> create(HttpServletRequest r,@RequestHeader("Idempotency-Key") String key,@RequestBody Map<String,Object> body){
        return activities.save(Actor.current(r),"",body,key);
    }
    /** ADMIN 修改或归档本公司活动；需当前 version、reason 和幂等键，跨公司404，旧版本409。 */
    @PutMapping("/{id}")
    public Map<String,Object> update(HttpServletRequest r,@PathVariable String id,@RequestHeader("Idempotency-Key") String key,@RequestBody Map<String,Object> body){
        return activities.save(Actor.current(r),id,body,key);
    }
    /** ADMIN 下载含示例的 CSV/XLSX，无版本或幂等要求；非法格式400，越权403。 */
    @GetMapping("/imports/template")
    public ResponseEntity<byte[]> template(HttpServletRequest r,@RequestParam(defaultValue="xlsx") String format){
        var f=activities.template(Actor.current(r),format);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.parseMediaType(f.contentType()))
            .header("Content-Disposition",ContentDisposition.attachment().filename(f.filename(),StandardCharsets.UTF_8).build().toString()).body(f.bytes());
    }
    /** ADMIN 预检文件，逐行返回分类和行号；同公司相同文件附带 replayed/importId/applied/skipped 原批次回执。
     * 不写活动，无版本或幂等键，超限413；跨公司不返回历史批次，权限不足403。 */
    @PostMapping(value="/imports/preview",consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String,Object> preview(HttpServletRequest r,@RequestPart MultipartFile file)throws IOException{
        try(var in=file.getInputStream()){return activities.preview(Actor.current(r),file.getOriginalFilename(),in.readNBytes(1024*1024+1));}
    }
    /** 上传 ADMIN 以幂等键、skipInvalid 确认批次；不需版本，跨人404、过期409，返回实际写入及跳过数。 */
    @PostMapping("/imports/{id}/confirm")
    public Map<String,Object> confirm(HttpServletRequest r,@PathVariable String id,@RequestHeader("Idempotency-Key") String key,@RequestBody Map<String,Object> body){
        return activities.confirm(Actor.current(r),id,body,key);
    }
}
