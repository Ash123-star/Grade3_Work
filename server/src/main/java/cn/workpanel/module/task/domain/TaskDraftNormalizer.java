package cn.workpanel.module.task.domain;
import cn.workpanel.module.task.controller.*;
import cn.workpanel.module.task.application.*;
import cn.workpanel.module.task.dto.*;
import cn.workpanel.module.task.infrastructure.*;

import cn.workpanel.core.ApiError;
import cn.workpanel.core.Db;
import java.time.DateTimeException;
import java.time.OffsetDateTime;
import java.util.*;

/** 派发请求的字段白名单、服务端字段拒绝、默认值与去重排序；纯函数，不访问数据库。 */
public final class TaskDraftNormalizer {
    private TaskDraftNormalizer() {}
    public static final Set<String> ALLOWED=Set.of("title","participants","startAt","deadline","group","content","urgency","labelId","labelIds","attachments","acceptanceChecklist","ownerId","collaborators","progressNote");
    public static final Set<String> SERVER_MANAGED=Set.of("id","issuerId","phase","status","state","version","completion","completed","progress","createdAt");
    public static final Set<String> URGENCY=Set.of("URGENT","NORMAL","LOW");
    public static final int MAX_REFERENCES=100;

    public static TaskDraft normalize(Map<String,Object> raw) {
        for(String key:raw.keySet()) if(SERVER_MANAGED.contains(key)) throw ApiError.bad("SERVER_MANAGED_FIELD","字段由服务端管理: "+key);
        Db.fields(raw,ALLOWED.toArray(String[]::new));
        String title=Db.required(raw,"title"); if(title.length()>200) throw ApiError.bad("TITLE_LENGTH","标题过长");
        var participants=new TreeSet<>(ids(raw,"participants"));
        // 仅兼容尚未升级的写入方；规范化结果不保留负责人/协作人字段。
        if(participants.isEmpty()) { participants.add(Db.required(raw,"ownerId")); participants.addAll(ids(raw,"collaborators")); }
        if(participants.isEmpty()) throw ApiError.bad("INVALID_LIST","至少需要一名参与人");
        String deadline=Db.required(raw,"deadline");
        try { OffsetDateTime.parse(deadline); } catch(DateTimeException e) { throw ApiError.bad("INVALID_DATE","deadline 必须带时区"); }
        String startAt=text(raw,"startAt");
        if(startAt!=null) try { OffsetDateTime.parse(startAt); } catch(DateTimeException e) { throw ApiError.bad("INVALID_DATE","startAt 必须带时区"); }
        Object u=raw.getOrDefault("urgency","NORMAL");
        if(!(u instanceof String urgency)||!URGENCY.contains(urgency)) throw ApiError.bad("INVALID_URGENCY","urgency: URGENT/NORMAL/LOW");
        String content=text(raw,"content");
        String legacyProgress=text(raw,"progressNote");
        if(legacyProgress!=null) content=(content==null?"":content)+(content==null||content.isEmpty()?"":"\n\n")+legacyProgress;
        var labelIds=new TreeSet<>(ids(raw,"labelIds"));
        String legacyLabelId=text(raw,"labelId");
        if(legacyLabelId!=null) {
            if(!labelIds.isEmpty() && !(labelIds.size()==1 && labelIds.contains(legacyLabelId)))
                throw ApiError.bad("LABEL_CONTRACT_CONFLICT","labelId 与 labelIds 不能同时表示不同标签");
            labelIds.add(legacyLabelId);
        }
        return new TaskDraft(title,List.copyOf(participants),startAt,deadline,urgency,text(raw,"group"),content,List.copyOf(labelIds),
                List.copyOf(new TreeSet<>(ids(raw,"attachments"))),AcceptanceChecklist.normalize(raw.get("acceptanceChecklist")));
    }

    /** v2 摘要：基于规范化内容，顺序与重复不影响结果。 */
    public static String hash(Db db,TaskDraft draft) { return Db.hash(db.write(draft.body())); }

    /** Accept the published single-label v2 representation only when it expresses the same draft. */
    public static boolean matchesHash(Db db,TaskDraft draft,String stored) {
        if(hash(db,draft).equals(stored)) return true;
        if(draft.labelIds().size()>1) return false;
        var previous=new TreeMap<String,Object>(draft.body());
        previous.remove("labelIds");
        if(!draft.labelIds().isEmpty()) previous.put("labelId",draft.labelIds().getFirst());
        return Db.hash(db.write(previous)).equals(stored);
    }

    /** v1 摘要：V4 之前的算法，原始请求补默认紧急度后按键排序。 */
    public static String legacyHash(Db db,Map<String,Object> raw) {
        var c=new LinkedHashMap<>(raw); c.putIfAbsent("urgency","NORMAL"); return Db.hash(db.write(new TreeMap<>(c)));
    }

    public static String text(Map<String,Object> raw,String key) {
        if(!raw.containsKey(key)||raw.get(key)==null) return null;
        if(!(raw.get(key) instanceof String s)||s.length()>20000) throw ApiError.bad("INVALID_FIELD","需要有效文本: "+key);
        return s;
    }

    public static List<String> ids(Map<String,Object> raw,String key) {
        Object o=raw.get(key); if(o==null) return List.of();
        if(!(o instanceof List<?> list)||list.size()>MAX_REFERENCES||list.stream().anyMatch(x->!(x instanceof String s)||s.isBlank())) throw ApiError.bad("INVALID_LIST","列表无效: "+key);
        return list.stream().map(Object::toString).toList();
    }
}
