package cn.workpanel.module.customer.domain;

import cn.workpanel.core.ApiError;
import java.time.*;

/** Inclusive start and exclusive end refer to submission, not approval. */
public record ProgressFilter(String actorId,String method,Instant from,Instant to) {
    public static final ProgressFilter ALL=new ProgressFilter(null,null,null,null);

    public static ProgressFilter parse(String actor,String method,String from,String to) {
        if(actor!=null && (actor.isBlank() || actor.length()>128 || actor.indexOf(0)>=0))
            throw ApiError.bad("INVALID_FILTER","跟进人无效");
        if(method!=null && !FollowupInput.METHODS.contains(method))
            throw ApiError.bad("INVALID_FILTER","跟进方式无效");
        try {
            Instant start=from==null?null:OffsetDateTime.parse(from).toInstant();
            Instant end=to==null?null:OffsetDateTime.parse(to).toInstant();
            if(start!=null && end!=null && !start.isBefore(end))
                throw ApiError.bad("INVALID_FILTER","结束时间须晚于开始时间");
            return new ProgressFilter(actor,method,start,end);
        } catch(DateTimeException e) {
            throw ApiError.bad("INVALID_FILTER","请提供带时区的起止时间");
        }
    }
}
