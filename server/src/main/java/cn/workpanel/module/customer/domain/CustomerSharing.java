package cn.workpanel.module.customer.domain;
import cn.workpanel.core.*;
import cn.workpanel.module.memory.application.*;
import cn.workpanel.module.memory.infrastructure.*;

import cn.workpanel.*;
import java.util.*;

/** 纯字段授权规则；未知字段永不默认公开。 */
public final class CustomerSharing {
    public static final Set<String> FIELDS;
    static {
        var fields=new HashSet<>(CustomerProfileFields.COLUMNS.keySet());
        fields.addAll(List.of("kind","name","phone","email","externalId","note","status","ownerId","ownerName","contacts","lastFollowUpAt"));
        FIELDS=Set.copyOf(fields);
    }
    private CustomerSharing() {}
    public static boolean founder(Actor a) { return "FOUNDER".equals(a.role()); }
    /** 公司范围由查询约束；只授予读取，不改变创始人写权限及专项金额授权。 */
    public static boolean canReadAll(Actor a) { return founder(a) || a.admin(); }
    public static boolean allowsFollowup(String resource) {
        return resource.startsWith("field:") && !resource.equals("field:name")
            || resource.startsWith("contact:") || resource.startsWith("entry:") || resource.startsWith("progress:")
            || Set.of("collection:entries","collection:progress").contains(resource);
    }
    public static void requireFounder(Actor a) { if(!founder(a)) throw ApiError.forbidden(); }
    public static Map<String,Object> project(Map<String,Object> customer,Set<String> grants) {
        var result=new LinkedHashMap<String,Object>();
        result.put("id",customer.get("id"));
        for(String field:FIELDS) if(grants.contains("field:"+field)&&customer.containsKey(field)) result.put(field,customer.get(field));
        if(result.containsKey("ownerId"))result.put("ownerIds",customer.get("ownerIds"));
        if(result.containsKey("ownerName")&&customer.get("owners") instanceof List<?> owners)
            result.put("owners",result.containsKey("ownerId")?owners:owners.stream().map(o->{
                var row=new LinkedHashMap<>((Map<?,?>)o);row.remove("id");return row;
            }).toList());
        if(!result.containsKey("contacts")&&customer.get("contacts") instanceof List<?> contacts) {
            var visible=contacts.stream().filter(c->c instanceof Map<?,?> m&&grants.contains("contact:"+m.get("id"))).toList();
            if(!visible.isEmpty()) result.put("contacts",visible);
        }
        return result;
    }
    public static Set<String> resources(Object raw) {
        if(!(raw instanceof List<?> list)||list.size()>200) throw ApiError.bad("INVALID_RESOURCES","授权条目必须为最多200项的列表");
        var result=new TreeSet<String>();
        for(Object item:list) {
            if(!(item instanceof String text)||!text.matches("(field|entry|progress|contact|collection):[^:]{1,200}")||!result.add(text))
                throw ApiError.bad("INVALID_RESOURCES","授权条目无效或重复");
        }
        return result;
    }
    public static List<String> attachments(Object raw) {
        if(raw==null) return List.of();
        if(!(raw instanceof List<?> list)||list.size()>5) throw ApiError.bad("INVALID_ATTACHMENTS","一次最多5份附件");
        var ids=new TreeSet<String>();
        for(Object value:list) {
            if(!(value instanceof String id)||id.isBlank()||id.length()>200||!ids.add(id))
                throw ApiError.bad("INVALID_ATTACHMENTS","附件ID无效或重复");
        }
        return List.copyOf(ids);
    }
    /** Discovery must never reveal whether a guessed individual contact or entry exists. */
    public static Set<String> requestable(Object raw) {
        var items=resources(raw);
        if(items.isEmpty()||items.stream().anyMatch(k->!(k.startsWith("field:")&&FIELDS.contains(k.substring(6)))
                &&!Set.of("collection:entries","collection:progress","collection:memberSummary","collection:memberHistory").contains(k)))
            throw ApiError.bad("INVALID_RESOURCES","请选择可申请的资料类别");
        return items;
    }
}
