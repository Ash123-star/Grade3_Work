package cn.workpanel.module.task.infrastructure;
import cn.workpanel.core.*;
import cn.workpanel.module.task.domain.TaskAccess;
import cn.workpanel.module.task.dto.TaskListView;
import org.springframework.stereotype.Repository;
import java.time.*;
import java.util.*;
/** 任务表只读分页、筛选和选项共用服务端组织范围。 */
@Repository
public class TaskManagementRepository {
 private final Db db;
 public TaskManagementRepository(Db db){this.db=db;}
 private static final String PHASE="CASE t.phase WHEN 'DISPATCHED' THEN '待接收' WHEN 'RECEIVED' THEN '进行中' WHEN 'FEEDBACK' THEN '待验收' WHEN 'ACCEPTED' THEN '已验收' WHEN 'ARCHIVED' THEN '已归档' WHEN 'WITHDRAWN' THEN '已撤回' ELSE '情况未知' END";
 private static final Map<String,String> DATES=Map.of("开始时间","t.start_at","截止时间","t.deadline","派发时间","dispatched.at");
 private static final String FROM=" FROM tasks t LEFT JOIN LATERAL (SELECT min(e.created_at) at FROM task_events e WHERE e.company_id=t.company_id AND e.task_id=t.id AND e.type='DISPATCHED') dispatched ON true ";
 private String values(String column){return switch(column){
 case "任务名称" -> "SELECT t.title value";
 case "完成情况" -> "SELECT "+PHASE+" value";
 case "标签" -> "SELECT l.name value FROM task_label_links x JOIN task_labels l ON l.company_id=x.company_id AND l.id=x.label_id WHERE x.company_id=t.company_id AND x.task_id=t.id";
 case "参与人" -> "SELECT u.name value FROM task_participants p JOIN users u ON u.company_id=p.company_id AND u.id=p.user_id WHERE p.company_id=t.company_id AND p.task_id=t.id";
 default -> throw ApiError.bad("INVALID_FILTER","任务筛选列无效");};}
 public List<String> options(Actor a,String column){var scope=TaskAccess.scope(a);return db.rows("SELECT DISTINCT coalesce(v.value,'') value FROM tasks t LEFT JOIN LATERAL ("+values(column)+") v ON true WHERE "+scope.sql()+" ORDER BY value",scope.args().toArray()).stream().map(r->Db.str(r,"value")).toList();}
 public Map<String,Object> page(Actor a,int cursor,int limit,String search,Map<String,Object> filters,Map<String,Object> dates){
 var scope=TaskAccess.scope(a);var args=new ArrayList<Object>(scope.args());var where=new StringBuilder(scope.sql());
 if(search.length()>200)throw ApiError.bad("INVALID_SEARCH","关键词最多200字");
 if(!search.isBlank()){
 String like="%"+search.trim().replace("\\","\\\\").replace("%","\\%").replace("_","\\_")+"%";
 where.append(" AND (t.title ILIKE ? OR "+PHASE+" ILIKE ? OR EXISTS (SELECT 1 FROM ("+values("标签")+") v WHERE v.value ILIKE ?) OR EXISTS (SELECT 1 FROM ("+values("参与人")+") v WHERE v.value ILIKE ?) OR to_char(t.start_at AT TIME ZONE 'Asia/Shanghai','YYYY-MM-DD HH24:MI') ILIKE ? OR to_char(t.deadline AT TIME ZONE 'Asia/Shanghai','YYYY-MM-DD HH24:MI') ILIKE ? OR to_char(dispatched.at AT TIME ZONE 'Asia/Shanghai','YYYY-MM-DD HH24:MI') ILIKE ?)");for(int i=0;i<7;i++)args.add(like);
 }
 for(var f:filters.entrySet()){
 String query=values(f.getKey());
 if(!(f.getValue() instanceof List<?> selected)||selected.size()>100||selected.stream().anyMatch(x->!(x instanceof String s)||s.length()>200))throw ApiError.bad("INVALID_FILTER","筛选值无效");
 if(selected.isEmpty())continue;
 where.append(" AND EXISTS (SELECT 1 FROM (SELECT coalesce(v.value,'') value FROM (SELECT 1) anchor LEFT JOIN LATERAL ("+query+") v ON true) choices WHERE choices.value IN (SELECT jsonb_array_elements_text(?::jsonb)))");args.add(db.write(selected));
 }
 for(var d:dates.entrySet()){
 String field=DATES.get(d.getKey());if(field==null)throw ApiError.bad("INVALID_FILTER","日期列无效");
 LocalDate day;try{day=LocalDate.parse((String)d.getValue());}catch(Exception e){throw ApiError.bad("INVALID_FILTER","日期格式无效");}
 String begin=day.atStartOfDay(ZoneId.of("Asia/Shanghai")).toOffsetDateTime().toString(),end=day.plusDays(1).atStartOfDay(ZoneId.of("Asia/Shanghai")).toOffsetDateTime().toString();
 if(d.getKey().equals("截止时间")){where.append(" AND "+field+"<?::timestamptz");args.add(end);}else{where.append(" AND "+field+">=?::timestamptz");args.add(begin);if(d.getKey().equals("派发时间")){where.append(" AND "+field+"<?::timestamptz");args.add(end);}}
 }
 long total=db.count("SELECT count(*)"+FROM+"WHERE "+where,args.toArray());var pageArgs=new ArrayList<Object>();pageArgs.add(a.id());pageArgs.addAll(args);pageArgs.add(limit);pageArgs.add(cursor);
 var items=db.rows("SELECT t.id,t.issuer_id,t.title,t.start_at,t.deadline,t.phase,t.version,t.created_at,dispatched.at dispatch_at,(pin.task_id IS NOT NULL) pinned,pin.pinned_at"+FROM+"LEFT JOIN task_pins pin ON pin.task_id=t.id AND pin.user_id=? WHERE "+where+" ORDER BY (pin.task_id IS NOT NULL) DESC,pin.pinned_at DESC,t.deadline,t.id LIMIT ? OFFSET ?",pageArgs.toArray()).stream().map(t->TaskListView.of(db,t)).toList();
 var result=new LinkedHashMap<String,Object>();result.put("items",items);result.put("total",total);result.put("nextCursor",cursor+items.size()<total?Integer.toString(cursor+items.size()):null);return result;
 }
}
