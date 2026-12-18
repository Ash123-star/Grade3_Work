package cn.workpanel.module.task.api;

import cn.workpanel.shared.api.ActorContext;
import java.util.Map;

/** 任务模块公共接口；调用方不得直接依赖 tasks 表或任务 Controller。 */
public interface TaskApi {
    /** 获取任务详情及事件时间线；越权资源应映射为统一资源错误。 */
    Map<String, Object> get(ActorContext actor, String taskId);

    /** 提交任务创建申请；校验派发资格、参与人集合、幂等键和跨公司隔离。返回 TASK_CREATE 审核。 */
    Map<String, Object> create(ActorContext actor, Map<String, Object> command, String idempotencyKey);

    /** 追加任务生命周期事件；实现负责校验当前阶段和操作者权限。 */
    Map<String, Object> appendEvent(ActorContext actor, String taskId, Map<String, Object> command);

    /** 提交转派复核申请；通过前不得改变负责人、参与人或任务状态。 */
    Map<String, Object> requestReassignment(ActorContext actor, String taskId, Map<String, Object> command);

    /** 提交改期复核申请；通过前不得改变截止时间或任务状态。 */
    Map<String, Object> requestReschedule(ActorContext actor, String taskId, Map<String, Object> command);
}
