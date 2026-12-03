package cn.workpanel.module.customer.domain;

import cn.workpanel.core.ApiError;
import java.net.URI;
import java.util.*;

/** Shared validation and a closed mapping from public field keys to database columns. */
public final class CustomerProfileFields {
    private CustomerProfileFields() {}
    public static final Map<String,String> COLUMNS=Map.ofEntries(
        Map.entry("gender","gender"),Map.entry("birthDate","birth_date"),Map.entry("wechat","wechat"),
        Map.entry("address","address"),Map.entry("creditCode","credit_code"),Map.entry("industry","industry"),
        Map.entry("companyScale","company_scale"),Map.entry("website","website"),Map.entry("companyProfile","company_profile"),
        Map.entry("source","source"),Map.entry("tier","tier"),Map.entry("lifecycleStage","lifecycle_stage"),Map.entry("tags","tags"));
    public static final Map<String,Set<String>> ENUMS=Map.of(
        "gender",Set.of("男","女"),"companyScale",Set.of("MICRO","SMALL","MEDIUM","LARGE"),
        "source",Set.of("MALL","PERFORMANCE","PRIVATE_BANQUET","COMPANY_VISIT","SALON","PARTNER_REFERRAL","OTHER"),
        "tier",Set.of("STANDARD","SILVER","GOLD","BLACK_VIP","STRATEGIC"),
        "lifecycleStage",Set.of("LEAD","PROSPECT","ACTIVE_CUSTOMER","AT_RISK","ARCHIVED"));
    private static final Set<String> ENTERPRISE=Set.of("creditCode","industry","companyScale","website","companyProfile");
    static Map<String,Object> parse(Map<String,Object> body,String kind) {
        var result=new LinkedHashMap<String,Object>();
        for(String key:COLUMNS.keySet()) {
            if(!body.containsKey(key))continue;
            Object raw=body.get(key);
            if(key.equals("tags")) {
                if(!(raw instanceof List<?> list)||list.size()>20) throw invalid(key);
                var tags=new LinkedHashSet<String>();
                for(Object item:list) if(!(item instanceof String s)||s.isBlank()||s.strip().codePointCount(0,s.strip().length())>30||!tags.add(s.strip()))throw invalid(key);
                result.put(key,List.copyOf(tags));continue;
            }
            if(raw!=null&&!(raw instanceof String))throw invalid(key);
            String s=raw==null?"":raw.toString().strip();
            if(s.isEmpty()) {
                result.put(key,switch(key){case "tier"->"STANDARD";case "lifecycleStage"->"LEAD";default->null;});continue;
            }
            int max=switch(key){case "wechat","industry"->64;case "address","website"->255;case "companyProfile"->1000;default->32;};
            if(s.codePointCount(0,s.length())>max || ENTERPRISE.contains(key)&&!kind.equals("ENTERPRISE") ||
                Set.of("gender","birthDate").contains(key)&&!kind.equals("INDIVIDUAL") ||
                ENUMS.containsKey(key)&&!ENUMS.get(key).contains(s))throw invalid(key);
            if(key.equals("creditCode")&&!s.matches("[0-9A-Z]{18}"))throw invalid(key);
            if(key.equals("website")) {
                try {var uri=URI.create(s);if(uri.getHost()==null||!Set.of("http","https").contains(uri.getScheme()))throw invalid(key);}
                catch(IllegalArgumentException e){throw invalid(key);}
            }
            result.put(key,key.equals("birthDate")?CustomerDraft.date(s,key).toString():s);
        }
        return result;
    }
    static String phone(String s) {
        if(!s.isEmpty()&&!s.matches("(?:\\+?86[- ]?)?1[3-9]\\d{9}|0\\d{2,3}[- ]?\\d{7,8}(?:-\\d{1,6})?|\\+[1-9][0-9 -]{6,30}"))throw invalid("phone");
        return s;
    }
    private static ApiError invalid(String key){return ApiError.bad("INVALID_CUSTOMER_FIELD","客户字段无效: "+key);}
}
