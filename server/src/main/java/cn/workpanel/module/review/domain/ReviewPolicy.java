package cn.workpanel.module.review.domain;
import cn.workpanel.core.*;
import cn.workpanel.module.memory.application.*;
import cn.workpanel.module.memory.infrastructure.*;

import cn.workpanel.*;
import java.util.Map;

/** 审核输入、自审和终态规则；不依赖 HTTP 或数据库。 */
public final class ReviewPolicy {
    public static final String OFFLINE_DELIVERY = "OFFLINE_DELIVERY";
    public static boolean customerRequest(Object kind){return customerChange(kind)||"CUSTOMER_FOLLOWUP".equals(kind);}
    public static boolean customerChange(Object kind){return "CUSTOMER_UPDATE".equals(kind)||"CUSTOMER_ENTRY_UPDATE".equals(kind)||"CUSTOMER_ACCESS".equals(kind);}

    public static String mode(Actor applicant,String kind) {
        if(kind.equals("MEMBERSHIP")) return "ADMIN_MEMBERSHIP";
        if(customerRequest(kind)) return "CUSTOMER_TEAM";
        if(kind.equals(OFFLINE_DELIVERY) || !applicant.role().equals("FOUNDER")) return "DIRECT_MANAGER";
        return null;
    }

    public static boolean eligibleOfflineOperator(cn.workpanel.core.Actor actor) {
        return (actor.admin() || "FOUNDER".equals(actor.role())) && "ACTIVE".equals(actor.status()) && !actor.mustChange();
    }

    private ReviewPolicy() { }
    public static boolean decision(Map<String, Object> command) {
        Db.fields(command, "approve", "reason", "expectedVersion");
        if (!(command.get("approve") instanceof Boolean)) throw ApiError.bad("INVALID_DECISION", "approve 必须为布尔值");
        expectedVersion(command);
        if (command.containsKey("reason") && !(command.get("reason") instanceof String)) throw ApiError.bad("INVALID_FIELD", "reason 必须为文本");
        return (boolean) command.get("approve");
    }
    public static int expectedVersion(Map<String, Object> command) {
        Object value=command.get("expectedVersion");
        if (!(value instanceof Number number) || number.doubleValue()!=number.intValue() || number.intValue()<0)
            throw ApiError.bad("INVALID_VERSION", "需要有效 expectedVersion");
        return number.intValue();
    }
    public static void request(String actor, String applicant, String status) {
        if (actor.equals(applicant)) throw new ApiError(403, "SELF_REVIEW", "禁止审核自己的申请");
        if (!status.equals("PENDING")) throw ApiError.conflict();
    }
    public static void reason(boolean approve, String reason) {
        if (reason!=null&&reason.length()>20000) throw ApiError.bad("INVALID_FIELD","审核理由最多20000字");
        if (!approve && (reason==null||reason.isBlank())) throw ApiError.bad("REASON_REQUIRED", "驳回需填写原因");
    }
}
