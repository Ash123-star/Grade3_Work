package cn.workpanel.module.delivery.domain;

import cn.workpanel.core.ApiError;
import cn.workpanel.core.Db;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Map;
import java.util.Set;

public record ActivityDraft(String activityCode,String kind,String title,LocalDate businessDate,String location,String description,String status) {
    public static final Set<String> KINDS=Set.of("PERFORMANCE","PRIVATE_BANQUET","COMPANY_VISIT","SALON");
    public static ActivityDraft parse(Map<String,Object> body){
        String kind=Db.required(body,"kind"),date=Db.required(body,"businessDate");
        if(!KINDS.contains(kind))throw ApiError.bad("INVALID_KIND","活动类型无效");
        if(!date.matches("\\d{4}-\\d{2}-\\d{2}"))throw ApiError.bad("INVALID_DATE","活动日期格式应为 YYYY-MM-DD");
        String status=body.containsKey("status")?Db.required(body,"status"):"ACTIVE";
        if(!Set.of("ACTIVE","ARCHIVED").contains(status))throw ApiError.bad("INVALID_STATUS","活动状态无效");
        try{
            LocalDate day=LocalDate.parse(date);
            if(day.getYear()==0)throw ApiError.bad("INVALID_DATE","活动日期无效");
            return new ActivityDraft(optional(body,"activityCode",128),kind,DeliveryPolicy.text(body,"title",120),day,
                optional(body,"location",256),optional(body,"description",2000),status);
        }catch(DateTimeParseException e){throw ApiError.bad("INVALID_DATE","活动日期无效");}
    }
    private static String optional(Map<String,Object> body,String key,int max){
        Object raw=body.get(key);if(raw==null||raw instanceof String s&&s.isBlank())return null;
        return DeliveryPolicy.text(body,key,max);
    }
}
