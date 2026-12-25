package cn.workpanel.module.task.domain;
import cn.workpanel.module.task.controller.*;
import cn.workpanel.module.task.application.*;
import cn.workpanel.module.task.dto.*;
import cn.workpanel.module.task.infrastructure.*;

import cn.workpanel.core.Actor;
import cn.workpanel.core.ApiError;
import cn.workpanel.core.Db;
import java.util.*;

/** 任务参与人：同公司、在职、在派发人组织范围内；唯一事实来源为 task_participants。 */
public final class TaskParticipants {
    private TaskParticipants() {}

    public static void validate(Db db,Actor a,TaskDraft d) {
        validate(db,a,d,true);
    }
    public static void validate(Db db,Actor a,TaskDraft d,boolean restrictScope) {
        for(String person:d.participants()) {
            var rows=db.rows("SELECT * FROM users WHERE id=? AND company_id=? AND status='ACTIVE'",person,a.company());
            if(rows.isEmpty()) throw ApiError.notFound();
            if(restrictScope&&!a.canSeeUser(rows.getFirst())) throw ApiError.forbidden();
        }
    }

    /** 写入无角色参与人并为每人写既有的派发提醒 outbox（投递不在本模块）。 */
    public static void assign(Db db,Actor a,String taskId,TaskDraft d) {
        assign(db,a,taskId,d,Set.of(),1);
    }
    private static void assign(Db db,Actor a,String taskId,TaskDraft d,Set<String> previous,int version) {
        String hash=Db.hash(db.write(d.body()));
        for(String p:d.participants()) {
            db.update("INSERT INTO task_participants(task_id,user_id,company_id) VALUES (?,?,?) ON CONFLICT (task_id,user_id) DO NOTHING",taskId,p,a.company());
            if(!previous.contains(p)) {
                String key="assigned:"+taskId+":"+p+":"+version+":"+hash;
                db.notify(a,p,"TASK_ASSIGNED",taskId,key);
                db.update("UPDATE outbox_events SET body=?::jsonb WHERE dedup_key=? AND delivered_at IS NULL",db.write(Map.of("taskVersion",version,"actorId",a.id())),key);
            }
        }
    }

    public static void replace(Db db,Actor a,String taskId,TaskDraft d) {
        Set<String> previous=new HashSet<>();
        for(var row:db.rows("SELECT user_id FROM task_participants WHERE task_id=?",taskId)) previous.add(Db.str(row,"user_id"));
        int nextVersion=((Number)db.one("SELECT version FROM tasks WHERE id=?",taskId).get("version")).intValue()+1;
        db.update("DELETE FROM task_participants WHERE task_id=?",taskId); assign(db,a,taskId,d,previous,nextVersion);
    }

    public static List<Map<String,Object>> list(Db db,String taskId) {
        var rows=db.rows("SELECT DISTINCT u.id,u.name,u.profile->>'avatarAttachmentId' AS avatar_id FROM users u JOIN task_participants p ON p.user_id=u.id WHERE p.task_id=? ORDER BY u.id",taskId);
        if(!rows.isEmpty()) return rows;
        // 历史数据库升级失败时的安全只读兜底；V16 正常迁移后不会使用。
        return db.rows("SELECT DISTINCT u.id,u.name,u.profile->>'avatarAttachmentId' AS avatar_id FROM tasks t LEFT JOIN task_assignees a ON a.task_id=t.id JOIN users u ON u.id=t.owner_id OR u.id=a.user_id WHERE t.id=? ORDER BY u.id",taskId);
    }

    /** 仅查询已授权的当前页，返回值中不暴露用于分组的任务 ID。 */
    public static Map<String,List<Map<String,Object>>> forCards(Db db,String company,List<String> ids) {
        if(ids.isEmpty()) return Map.of();
        var args=new ArrayList<Object>();
        args.add(company);
        args.addAll(ids);
        var rows=db.rows("""
            SELECT p.task_id,u.id,u.name,u.profile->>'avatarAttachmentId' AS avatar_id
            FROM task_participants p JOIN users u ON u.id=p.user_id AND u.company_id=p.company_id
            WHERE p.company_id=? AND p.task_id IN (%s) ORDER BY p.task_id,u.id
            """.formatted(Db.placeholders(ids.size())),args.toArray());
        var result=new HashMap<String,List<Map<String,Object>>>();
        for(var row:rows) {
            String id=(String)row.remove("task_id");
            result.computeIfAbsent(id,key->new ArrayList<>()).add(row);
        }
        return result;
    }
}
