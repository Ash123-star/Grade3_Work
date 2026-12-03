package cn.workpanel.module.auth.application;

import cn.workpanel.shared.api.ActorContext;
import java.util.List;
import java.util.Map;

/**
 * 认证用例服务契约。HTTP 适配器通过该边界调用认证用例，数据库和会话实现由基础设施提供。
 */
public interface AuthApplicationService {
    /** 注册待确认员工；请求不得包含 role，返回用户标识和归属审核标识。 */
    Map<String, Object> register(Map<String, Object> command);

    /** 使用账号和密码创建会话；密码错误、停用账号和限流由实现映射为统一错误。 */
    Map<String, Object> login(Map<String, Object> command);

    /** 返回当前用户公开资料；不得包含密码、手机号或私人备注。 */
    Map<String, Object> current(ActorContext actor);

    /** 修改当前用户密码并撤销旧会话；要求旧密码正确且新密码满足策略。 */
    Map<String, Object> changePassword(ActorContext actor, Map<String, Object> command);

    /** 撤销当前会话；操作具有幂等语义。 */
    Map<String, Object> logout(ActorContext actor, String token);

    /** 公开的注册可选部门，不含公司业务数据。 */
    List<Map<String, Object>> registrationDepartments();
}
