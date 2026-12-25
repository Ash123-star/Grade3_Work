package cn.workpanel.module.task.application;
import cn.workpanel.core.*;
import cn.workpanel.module.memory.application.*;
import cn.workpanel.module.memory.infrastructure.*;
import cn.workpanel.module.task.controller.*;
import cn.workpanel.module.task.domain.*;
import cn.workpanel.module.task.dto.*;
import cn.workpanel.module.task.infrastructure.*;

import cn.workpanel.*;
import cn.workpanel.shared.application.CurrentActors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.time.*;
import java.util.*;

/** 列表保持旧日期模式；日历范围读取在单个一致性快照内绑定授权、总数、顺序和版本。 */
@Service
public class TaskQueryService {
    private static final String LIST_COLUMNS="t.id,t.issuer_id,t.title,t.start_at,t.deadline,t.version,t.created_at,(tp.task_id IS NOT NULL) AS pinned,tp.pinned_at,(SELECT min(e.created_at) FROM task_events e WHERE e.company_id=t.company_id AND e.task_id=t.id AND e.type='DISPATCHED') AS dispatch_at";
    /** 当前用户的个人置顶；只影响本人排序。 */
    private static final String PIN_JOIN=" LEFT JOIN task_pins tp ON tp.task_id=t.id AND tp.user_id=?";
    private static final String CARD_COLUMNS="t.id,t.issuer_id,t.title,t.start_at,t.deadline,t.phase,t.version,t.created_at";
    /** 最早真实 DISPATCHED 事件时间；缺失时为 NULL，不推测。 */
    private static final String DISPATCH_LATERAL=" LEFT JOIN LATERAL (SELECT min(e.created_at) AS dispatch_at FROM task_events e WHERE e.company_id=t.company_id AND e.task_id=t.id AND e.type='DISPATCHED') dispatched ON true";
    public final Db db; final ScheduleConstraints constraints; final CurrentActors actors;
    @Autowired public TaskQueryService(Db db,ScheduleConstraints constraints,CurrentActors actors) { this.db=db;this.constraints=constraints;this.actors=actors; }
    public TaskQueryService(Db db) { this(db,new ScheduleConstraints(false),null); }
    public record Query(int cursor,int limit,String search,String participantId,String date,String period,String from,String to,String snapshotToken,String ownerId) {
        public Query {
            participantId = participantId == null || participantId.isBlank() ? null : participantId.trim();
            ownerId = ownerId == null || ownerId.isBlank() ? null : ownerId.trim();
            if (participantId != null && ownerId != null && !participantId.equals(ownerId)) {
                throw ApiError.bad("INVALID_PARTICIPANT_FILTER", "ownerId 与 participantId 必须相同");
            }
            if (participantId == null) participantId = ownerId;
            ownerId = null;
        }
    public Query(int cursor,int limit,String search,String participantId,String date,String period,String from,String to) { this(cursor,limit,search,participantId,date,period,from,to,null,null); }
    public Query(int cursor,int limit,String search,String participantId,String date,String period) { this(cursor,limit,search,participantId,date,period,null,null,null,null); }
    }
    /** from/to 必须为带时区半开区间，最多 62 业务日；后页带原 token；超密度/快照变化不得截断。 */
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Map<String,Object> list(Actor identity,Query query) {
        Business.page(query.cursor(),query.limit());
        keyword(query.search());
        if(query.date()==null && query.period()!=null && query.from()==null && query.to()==null) throw ApiError.bad("INVALID_RANGE","period 必须与 date 一起提供");
        boolean calendar=query.from()!=null||query.to()!=null;
        Actor actor=calendar&&actors!=null?actors.fresh(identity):identity;
        Business.Range range=query.date()==null?null:Business.range(query.date(),query.period()==null?"day":query.period());
        var scope=Business.taskScope(actor);var args=new ArrayList<Object>(scope.args());
        String where=scope.sql()+" AND t.title ILIKE ?";args.add("%"+(query.search()==null?"":query.search())+"%");
        if(query.participantId()!=null) {
            validateParticipant(actor,query.participantId());
            where+=" AND EXISTS (SELECT 1 FROM task_participants p WHERE p.task_id=t.id AND p.user_id=?)";args.add(query.participantId());
        }
        if(calendar) {
            if(query.date()!=null || query.period()!=null)throw ApiError.bad("INVALID_RANGE","不能混用日历范围与旧日期筛选");
            var bounds=range(query.from(),query.to());
            where+=" AND (t.start_at IS NULL OR t.start_at<=t.deadline) AND COALESCE(t.start_at,t.deadline)<?::timestamptz AND t.deadline>=?::timestamptz";
            args.add(bounds[1].toInstant().toString());args.add(bounds[0].toInstant().toString());
            // 有界读取同时给出摘要、总数与页，避免 count/page 跨快照及旧游标的假终点。
            var calendarArgs=new ArrayList<Object>(args);calendarArgs.add(0,actor.id());
            var rows=db.rows("SELECT "+LIST_COLUMNS+",t.phase FROM tasks t"+PIN_JOIN+" WHERE "+where+" ORDER BY t.deadline,t.id LIMIT 5001",calendarArgs.toArray());
            if(rows.size()>5000)throw new ApiError(422,"CALENDAR_RANGE_TOO_DENSE","日历范围超过 5000 条，请缩小范围或使用任务列表");
            var ordered=rows.stream().map(t->List.of(t.get("id"),t.get("version"))).toList();
            String fingerprint=actors==null?actor.toString():actors.fingerprint(actor);
            String token=Db.hash(db.write(Arrays.asList("calendar-snapshot-v1",fingerprint,actor.status(),actor.mustChange(),query.search(),query.participantId(),bounds[0].toString(),bounds[1].toString(),ordered)));
            // Older published clients did not send snapshots. Preserve their
            // scoped paging; the new calendar reader requires and binds tokens.
            if(query.snapshotToken()!=null&&!query.snapshotToken().equals(token))throw new ApiError(409,"CALENDAR_SNAPSHOT_CHANGED","日历数据已变化，请整轮重读");
            if(query.cursor()>rows.size() || query.cursor()==rows.size()&&query.cursor()>0) throw ApiError.bad("INVALID_PAGE","游标超出日历范围");
            int end=(int)Math.min(rows.size(),(long)query.cursor()+query.limit());
            var items=projectPage(actor,rows.subList(query.cursor(),end),true);
            var result=new LinkedHashMap<String,Object>();result.put("items",items);result.put("total",rows.size());
            result.put("nextCursor",end<rows.size()?String.valueOf(end):null);result.put("snapshotToken",token);result.put("scheduleConstraints",constraints.view());return result;
        }
        if(range!=null) { where+=" AND (t.start_at IS NULL OR t.start_at<=t.deadline) AND COALESCE(t.start_at,t.deadline)<?::timestamptz AND t.deadline>=?::timestamptz";args.add(range.to().toString());args.add(range.from().toString()); }
        long total=db.count("SELECT count(*) FROM tasks t WHERE "+where,args.toArray());args.add(0,actor.id());args.add(query.limit());args.add(query.cursor());
        var rows=db.rows("SELECT "+LIST_COLUMNS+",t.phase FROM tasks t"+PIN_JOIN+" WHERE "+where+" ORDER BY (tp.task_id IS NOT NULL) DESC,tp.pinned_at DESC,t.deadline,t.id LIMIT ? OFFSET ?",args.toArray());
        var items=projectPage(actor,rows,true);
        return Map.of("items",items,"total",total,"nextCursor",String.valueOf((long)query.cursor()+query.limit()),"scheduleConstraints",constraints.view());
    }
    /**
     * 查询当前 Actor 本人参与的任务卡片历史，不按完成状态过滤，包含撤回、验收与归档记录。
     * dispatchAt 来自最早真实 DISPATCHED 事件；缺少事件时间的旧数据排在末尾，同时间按 id 稳定排序。
     * cursor 为稳定偏移分页，limit 范围 1–100；本只读 GET 不要求幂等键。
     */
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Map<String,Object> receivedCard(Actor actor,int cursor,int limit,String search) {
        Business.page(cursor,limit);
        String pattern="%"+keyword(search)+"%";
        // 本人参与已满足 TaskAccess 的参与人分支；按公司和本人走参与表索引，主键保证每个任务只出现一次。
        String from=" FROM task_participants personal JOIN tasks t ON t.id=personal.task_id AND t.company_id=personal.company_id";
        String where=" WHERE personal.company_id=? AND personal.user_id=? AND t.title ILIKE ?";
        long total=db.count("SELECT count(*)"+from+where,actor.company(),actor.id(),pattern);
        var rows=db.rows("SELECT "+CARD_COLUMNS+",dispatched.dispatch_at"+from+DISPATCH_LATERAL
                +where+" ORDER BY dispatched.dispatch_at DESC NULLS LAST,t.id LIMIT ? OFFSET ?",
                actor.company(),actor.id(),pattern,limit,cursor);
        var items=projectPage(actor,rows,false);
        return Map.of("items",items,"total",total,"nextCursor",String.valueOf(cursor+items.size()));
    }

    /**
     * 高密度日历按天聚合摘要接口：支持单月万级任务场景下仅在数据库侧按业务日（Asia/Shanghai）聚合计数并返回每日最多 previewLimit 条预览，
     * 避免客户端拉取全部任务行造成内存与网络瓶颈；仍严格执行相同公司/角色/参与人权限范围。
     */
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Map<String,Object> calendarSummary(Actor identity,String from,String to,String search,String participantId,int previewLimit) {
        if(previewLimit<1 || previewLimit>10) throw ApiError.bad("INVALID_PREVIEW_LIMIT","previewLimit 须在 1 至 10 之间");
        String kw=keyword(search);
        Actor actor=actors!=null?actors.fresh(identity):identity;
        var bounds=range(from,to);
        var scope=Business.taskScope(actor);
        var args=new ArrayList<Object>(scope.args());
        String where=scope.sql()+" AND t.title ILIKE ?";
        args.add("%"+kw+"%");
        if(participantId!=null) {
            validateParticipant(actor,participantId);
            where+=" AND EXISTS (SELECT 1 FROM task_participants p WHERE p.task_id=t.id AND p.user_id=?)";
            args.add(participantId);
        }
        where+=" AND (t.start_at IS NULL OR t.start_at<=t.deadline) AND COALESCE(t.start_at,t.deadline)<?::timestamptz AND t.deadline>=?::timestamptz";
        String toIso=bounds[1].toInstant().toString(), fromIso=bounds[0].toInstant().toString();
        args.add(toIso); args.add(fromIso);

        ZoneId shanghai=ZoneId.of("Asia/Shanghai");
        LocalDate startDay=bounds[0].atZoneSameInstant(shanghai).toLocalDate();
        LocalDate endDay=bounds[1].minusNanos(1).atZoneSameInstant(shanghai).toLocalDate();

        long total=db.count("SELECT count(*) FROM tasks t WHERE "+where,args.toArray());

        var dayArgs=new ArrayList<Object>();
        dayArgs.add(startDay.toString());
        dayArgs.add(endDay.toString());
        dayArgs.addAll(args);
        dayArgs.add(previewLimit);

        String cte="""
            WITH days AS (
                SELECT d::date AS day FROM generate_series(?::date, ?::date, interval '1 day') AS d
            ),
            matched AS (
                SELECT t.id, t.title, t.start_at, t.deadline, t.phase, t.version,
                       (COALESCE(t.start_at, t.deadline) AT TIME ZONE 'Asia/Shanghai')::date AS s_day,
                       (t.deadline AT TIME ZONE 'Asia/Shanghai')::date AS e_day
                FROM tasks t
                WHERE %s
            ),
            expanded AS (
                SELECT days.day, m.id, m.title, m.start_at, m.deadline, m.phase, m.version,
                       COUNT(*) OVER (PARTITION BY days.day) AS day_count,
                       ROW_NUMBER() OVER (PARTITION BY days.day ORDER BY m.deadline, m.id) AS rn
                FROM days
                JOIN matched m ON m.s_day <= days.day AND m.e_day >= days.day
            )
            SELECT day::text AS day, day_count, id, title, start_at, deadline, phase, version
            FROM expanded
            WHERE rn <= ?
            ORDER BY day, deadline, id
            """.formatted(where);

        var rows=db.rows(cte, dayArgs.toArray());
        // 跨天任务会在多天出现，预览只按不同任务 ID 读取一次标签。
        var ids=rows.stream().map(row->Db.str(row,"id")).distinct().toList();
        var labels=TaskLabels.forCards(db,actor.company(),ids);
        var daysMap=new LinkedHashMap<String,Map<String,Object>>();
        for(var row:rows) {
            String day=Db.str(row,"day");
            int dayCount=((Number)row.get("day_count")).intValue();
            var entry=daysMap.computeIfAbsent(day,k->{
                var m=new LinkedHashMap<String,Object>();
                m.put("count",dayCount);
                m.put("overflow",Math.max(0,dayCount-previewLimit));
                m.put("items",new ArrayList<Map<String,Object>>());
                return m;
            });
            @SuppressWarnings("unchecked")
            var items=(List<Map<String,Object>>)entry.get("items");
            var item=new LinkedHashMap<String,Object>();
            item.put("id",row.get("id"));
            item.put("title",row.get("title"));
            item.put("start_at",row.get("start_at"));
            item.put("deadline",row.get("deadline"));
            item.put("phase",row.get("phase"));
            item.put("version",row.get("version"));
            var linked=labels.getOrDefault(Db.str(row,"id"),List.of());
            item.put("label",linked.isEmpty()?null:linked.getFirst());
            items.add(item);
        }
        var result=new LinkedHashMap<String,Object>();
        result.put("total",total);
        result.put("from",from);
        result.put("to",to);
        result.put("previewLimit",previewLimit);
        result.put("days",daysMap);
        return result;
    }

    private static String keyword(String search) {
        if(search==null) return "";
        if(search.length()>200) throw ApiError.bad("INVALID_SEARCH","关键词最多200字");
        return search;
    }

    /** 列表和参与卡片共用当前页的批量投影，卡片不返回列表专有的操作能力。 */
    private List<Map<String,Object>> projectPage(Actor actor,List<Map<String,Object>> rows,boolean includeCapabilities) {
        if(rows.isEmpty()) return List.of();
        var ids=rows.stream().map(row->Db.str(row,"id")).toList();
        var people=TaskParticipants.forCards(db,actor.company(),ids);
        var labels=TaskLabels.forCards(db,actor.company(),ids);
        return rows.stream().map(task->{
            String id=Db.str(task,"id");
            var item=TaskListView.of(task);
            var linked=labels.getOrDefault(id,List.of());
            // 保留升级前缺少参与人记录的历史任务只读兜底。
            item.put("participants",people.containsKey(id)?people.get(id):TaskParticipants.list(db,id));
            item.put("labels",linked);
            item.put("label",linked.isEmpty()?null:linked.getFirst());
            if(includeCapabilities) item.put("capabilities",Map.of("reschedule",constraints.mayMove(actor,task)));
            return item;
        }).toList();
    }
    public static OffsetDateTime[] range(String from,String to) {
        try {
            var begin=OffsetDateTime.parse(from);var end=OffsetDateTime.parse(to);
            if(!begin.isBefore(end) || Duration.between(begin,end).compareTo(Duration.ofDays(62))>0)throw new IllegalArgumentException();
            return new OffsetDateTime[]{begin.withOffsetSameInstant(ZoneOffset.UTC),end.withOffsetSameInstant(ZoneOffset.UTC)};
        } catch(RuntimeException e) {throw ApiError.bad("INVALID_RANGE","from/to 必须为有序带时区时刻，跨度不超过 62 日");}
    }
    private void validateParticipant(Actor actor,String id) {
        var user=db.one("SELECT * FROM users WHERE id=? AND company_id=?",id,actor.company());
        if(!actor.canSeeUser(user))throw ApiError.forbidden();
    }
}
