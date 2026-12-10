package cn.workpanel.module.organization.domain;

import cn.workpanel.core.ApiError;
import java.time.*;
import java.util.*;

public final class ContractLifecycle {
    private ContractLifecycle(){}
    public static void transition(String from,String to,boolean newAgreement) {
        boolean allowed=switch(from){
            case "DRAFT"->Set.of("READY_TO_SIGN","VOID").contains(to);
            case "READY_TO_SIGN"->Set.of("DRAFT","SIGNED","VOID").contains(to);
            case "SIGNED"->to.equals("ENDED")||to.equals("DRAFT")&&newAgreement;
            case "ENDED","VOID"->to.equals("DRAFT")&&newAgreement;
            default->false;
        };
        if(!allowed)throw new ApiError(409,"INVALID_CONTRACT_TRANSITION","当前合同状态不允许此操作");
    }
    public static LocalDate date(Object value,String field,boolean required){
        if(value==null||"".equals(value)){if(!required)return null;throw ApiError.bad("INVALID_CONTRACT_DATE",field+"必填");}
        try {String text=(String)value;if(!text.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}"))throw new IllegalArgumentException();
            LocalDate date=LocalDate.parse(text);if(date.getYear()<1)throw new IllegalArgumentException();return date;
        }catch(Exception e){throw ApiError.bad("INVALID_CONTRACT_DATE",field+"须为有效日期");}
    }
    public static void ready(Map<?,?> fields,String type,LocalDate start,LocalDate end){
        for(String key:List.of("employer","employee","term","work","hours","pay","benefits","protection","termination"))
            if(!(fields.get(key) instanceof String text)||text.isBlank())throw ApiError.bad("INCOMPLETE_CONTRACT","合同主要条款尚未填写完整");
        if(!Set.of("FIXED","INDEFINITE","TASK").contains(type)||start==null
                ||type.equals("FIXED")&&(end==null||end.isBefore(start))||!type.equals("FIXED")&&end!=null)
            throw ApiError.bad("INVALID_CONTRACT_DATE","请核对合同类型和期限");
    }
}
