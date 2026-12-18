package cn.workpanel.module.review.api;

import cn.workpanel.shared.api.ActorContext;
import java.util.Map;

/** 审核模块公共接口；其他模块通过该接口读取审核详情，不直接操作审核表。 */
public interface ReviewApi {
    /** 读取申请人或当前审核步骤可见的审核详情。 */
    Map<String, Object> get(ActorContext actor, String reviewId);
}
