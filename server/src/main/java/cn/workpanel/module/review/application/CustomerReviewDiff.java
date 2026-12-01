package cn.workpanel.module.review.application;

import java.util.*;

final class CustomerReviewDiff {
    private static final List<String> FIELDS=List.of("name","role","phone","email","decisionRole","wechat","isPrimary","note");

    private CustomerReviewDiff(){}

    static void minimizeContacts(Map<String,Object> before,Map<String,Object> after,Map<String,Object> result){
        var oldChanges=changes(before);
        var newChanges=changes(after);
        if(!oldChanges.containsKey("contacts")&&!newChanges.containsKey("contacts"))return;
        var oldContacts=contacts(oldChanges.remove("contacts"));
        var newContacts=contacts(newChanges.remove("contacts"));
        var ids=new LinkedHashSet<>(oldContacts.keySet());
        ids.addAll(newContacts.keySet());
        var oldDiff=new ArrayList<Map<String,Object>>();
        var newDiff=new ArrayList<Map<String,Object>>();
        for(String id:ids){
            var oldContact=oldContacts.get(id);
            var newContact=newContacts.get(id);
            var oldFields=new LinkedHashMap<String,Object>();
            var newFields=new LinkedHashMap<String,Object>();
            for(String field:FIELDS){
                Object oldValue=value(oldContact,field),newValue=value(newContact,field);
                if(!Objects.equals(oldValue,newValue)){
                    oldFields.put(field,oldValue);
                    newFields.put(field,newValue);
                }
            }
            if(oldFields.isEmpty())continue;
            if(!id.startsWith("#")){
                oldFields.put("id",id);
                newFields.put("id",id);
            }
            oldDiff.add(oldFields);
            newDiff.add(newFields);
        }
        if(!oldDiff.isEmpty()){
            oldChanges.put("contacts",oldDiff);
            newChanges.put("contacts",newDiff);
        }
        before.put("changes",oldChanges);
        after.put("changes",newChanges);
        result.put("before_value",before);
        result.put("candidate",after);
    }

    private static Map<String,Object> changes(Map<String,Object> snapshot){
        var result=new LinkedHashMap<String,Object>();
        if(snapshot.get("changes") instanceof Map<?,?> values)
            values.forEach((key,value)->result.put(key.toString(),value));
        return result;
    }

    private static Map<String,Map<?,?>> contacts(Object value){
        var result=new LinkedHashMap<String,Map<?,?>>();
        if(value instanceof List<?> list)
            for(int i=0;i<list.size();i++)
                if(list.get(i) instanceof Map<?,?> contact){
                    String id=Objects.toString(contact.get("id"),"").strip();
                    result.put(id.isEmpty()?"#"+i:id,contact);
                }
        return result;
    }

    private static Object value(Map<?,?> contact,String field){
        Object raw=contact==null?null:contact.get(field);
        if(field.equals("isPrimary"))return Boolean.TRUE.equals(raw);
        return Objects.toString(raw,"").strip();
    }
}
