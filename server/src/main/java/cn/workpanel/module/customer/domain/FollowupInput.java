package cn.workpanel.module.customer.domain;

import cn.workpanel.core.*;
import java.time.*;
import java.util.*;

/** Validate new submissions once; approval must accept a schedule that has since come due. */
public record FollowupInput(String stage,String note,String method,OffsetDateTime next,Map<String,String> details) {
    static final Set<String> METHODS=Set.of("PHONE","WECHAT","VISIT","CALLBACK","OTHER");
    private static final ZoneId SHANGHAI=ZoneId.of("Asia/Shanghai");
    public static FollowupInput parse(Map<String,Object> body,Instant now){
        Db.fields(body,"stage","note","attachmentIds","followUpType","nextFollowUpAt","followUpOther",
                "feedback","outcome","nextPlan","banquetPeriodId");
        String method=Db.required(body,"followUpType"),stage=Db.required(body,"stage"),note=Db.required(body,"note");
        if(!METHODS.contains(method))throw invalid("请选择有效跟进方式");
        if(stage.length()>100||note.length()>1000||stage.isBlank()||note.isBlank())throw invalid("主题须为1至100字，内容须为1至1000字");
        var extra=new LinkedHashMap<String,String>();
        for(String k:List.of("feedback","outcome","nextPlan","followUpOther","banquetPeriodId")){
            if(body.get(k)==null)continue;
            if(!(body.get(k) instanceof String text)||text.indexOf(0)>=0)throw invalid(k+"须为文本");
            text=text.strip();
            if(text.isEmpty())continue;
            if(text.length()>(k.equals("followUpOther")||k.equals("banquetPeriodId")?100:1000))throw invalid(k+"过长");
            if(k.equals("followUpOther")&&!method.equals("OTHER"))throw invalid("只有选择其他方式时可以补充说明");
            extra.put(k,text);
        }
        if ("OTHER".equals(method) && !extra.containsKey("followUpOther"))
            throw invalid("请填写具体跟进方式");
        OffsetDateTime next=null;
        if(body.get("nextFollowUpAt")!=null){
            String raw=Db.required(body,"nextFollowUpAt");
            try{
                boolean day=raw.length()==10;
                next=day?LocalDate.parse(raw).atTime(9,0).atZone(SHANGHAI).toOffsetDateTime():OffsetDateTime.parse(raw);
                if(next.getYear()>2100 || (day?next.toLocalDate().isBefore(now.atZone(SHANGHAI).toLocalDate()):!next.toInstant().isAfter(now)))
                    throw invalid("下次跟进不能早于当前时间或晚于2100年");
            }catch(DateTimeException ex){throw invalid("请填写有效日期或带时区的时间");}
        }
        return new FollowupInput(stage,note,method,next,Map.copyOf(extra));
    }
    private static ApiError invalid(String message){return ApiError.bad("INVALID_PROGRESS",message);}
}
