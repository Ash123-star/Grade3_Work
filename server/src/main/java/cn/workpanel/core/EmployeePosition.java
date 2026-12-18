package cn.workpanel.core;

import java.util.Map;
import java.util.Objects;

public final class EmployeePosition {
    private EmployeePosition() {}

    public static String parse(Object value) {
        if(value==null)return null;
        if(!(value instanceof String text)||text.chars().anyMatch(Character::isISOControl)||text.strip().length()>64)
            throw ApiError.bad("INVALID_JOB_TITLE","职务须为不超过64字的单行文本");
        return text.isBlank()?null:text.strip();
    }

    public static String label(Object jobTitle,Object businessPosition,Object role) {
        String custom=Objects.toString(jobTitle,"").strip();
        if(!custom.isEmpty())return custom;
        return switch(Objects.toString(businessPosition,"")){
            case "GENERAL_MANAGER" -> "总经理";
            case "DEPUTY_GENERAL_MANAGER" -> "副总经理";
            default -> switch(Objects.toString(role,"")){
                case "FOUNDER" -> "创始人";
                case "ADMIN" -> "管理员";
                case "DIRECTOR" -> "部门负责人";
                case "LEADER" -> "团队负责人";
                default -> "员工";
            };
        };
    }

    public static void enrich(Map<String,Object> row) {
        row.put("positionLabel",label(row.getOrDefault("jobTitle",row.get("job_title")),
            row.getOrDefault("businessPosition",row.get("business_position")),row.get("role")));
    }
}
