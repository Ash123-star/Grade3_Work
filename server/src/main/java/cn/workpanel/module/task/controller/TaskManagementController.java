package cn.workpanel.module.task.controller;
import cn.workpanel.core.Actor;
import cn.workpanel.module.task.application.TaskManagementService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;
import java.util.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
@RestController
@RequestMapping("/api/tasks/management")
public class TaskManagementController {
 private final TaskManagementService service;
 public TaskManagementController(TaskManagementService service){this.service=service;}
 /** v1只读任务表，当前组织范围。cursor>=0，limit 1..50，search<=200，filters为文本列数组JSON，dates为上海自然日JSON。返回items/total/nextCursor。400无效输入，401/403鉴权，无版本或幂等键。 */
 @Operation(summary="读取任务管理表",description="v1只读；服务端按实时组织权限筛选，cursor为非负偏移，limit为1到50。filters为任务名称/标签/参与人/完成情况到文本数组的JSON，同列或、跨列且；空字符串表示未设置。dates为开始时间下界、截止时间上界和派发自然日的JSON，按Asia/Shanghai解释。400无效输入，401/403鉴权，无版本或幂等键。")
 @ApiResponse(responseCode="200",content=@Content(schema=@Schema(ref="#/components/schemas/TaskPage")))
 @GetMapping public Map<String,Object> page(HttpServletRequest r,@RequestParam(defaultValue="0") int cursor,@RequestParam(defaultValue="50") int limit,@RequestParam(defaultValue="") String search,@RequestParam(defaultValue="{}") String filters,@RequestParam(defaultValue="{}") String dates){return service.page(Actor.current(r),cursor,limit,search,filters,dates);}
 /** v1只读选项，column为任务名称/标签/参与人/完成情况。只返回授权任务的去重文本，无正文。400无效列，401/403鉴权，无版本或幂等键。 */
 @Operation(summary="读取任务筛选选项",description="v1只读；column为任务名称、标签、参与人或完成情况。返回items文本数组，候选只来自当前组织范围的正式任务；空字符串为未设置。400无效列，401/403鉴权，无版本或幂等键。")
 @GetMapping("/options") public Map<String,Object> options(HttpServletRequest r,@RequestParam String column){return service.options(Actor.current(r),column);}
}
