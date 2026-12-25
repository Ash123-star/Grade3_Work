package cn.workpanel.module.task.infrastructure;
import cn.workpanel.core.*;
import cn.workpanel.module.memory.application.*;
import cn.workpanel.module.memory.infrastructure.*;
import cn.workpanel.module.task.controller.*;
import cn.workpanel.module.task.application.*;
import cn.workpanel.module.task.domain.*;
import cn.workpanel.module.task.dto.*;

import cn.workpanel.*;
import java.util.*;

/** 标签选择和投影；标签维护接口在 TaskLabelController，任务可不选或选择多个有效标签。 */
public final class TaskLabels {
    private TaskLabels() {}

    public static void validate(Db db,Actor actor,TaskDraft draft) {
        for(String labelId:draft.labelIds()) {
            var rows=db.rows("SELECT * FROM task_labels WHERE id=? AND company_id=? AND status='ACTIVE'",labelId,actor.company());
            if(rows.isEmpty()) throw ApiError.bad("INVALID_LABEL","标签不存在、已停用或不在当前公司");
            String department=Db.str(rows.getFirst(),"department_id");
            if(!department.isEmpty()&&!actor.global()&&!department.equals(actor.department())) throw ApiError.forbidden();
        }
    }

    public static void replace(Db db,Actor actor,String taskId,TaskDraft draft) {
        db.update("DELETE FROM task_label_links WHERE task_id=?",taskId);
        for(String labelId:draft.labelIds()) db.update("INSERT INTO task_label_links(task_id,label_id,company_id) VALUES (?,?,?)",taskId,labelId,actor.company());
    }

    public static Map<String,Object> find(Db db,String taskId) {
        var rows=db.rows("SELECT l.id,l.name,l.category,l.color,l.status,l.version FROM task_label_links x JOIN task_labels l ON l.id=x.label_id WHERE x.task_id=? ORDER BY l.name,l.id",taskId);
        return rows.isEmpty()?null:rows.getFirst();
    }

    public static List<Map<String,Object>> list(Db db,String taskId) {
        return db.rows("SELECT l.id,l.name,l.category,l.color,l.status,l.version FROM task_label_links x JOIN task_labels l ON l.id=x.label_id WHERE x.task_id=? ORDER BY l.name,l.id",taskId);
    }

    /** 仅查询已授权的当前页，返回值中不暴露用于分组的任务 ID。 */
    public static Map<String,List<Map<String,Object>>> forCards(Db db,String company,List<String> ids) {
        if(ids.isEmpty()) return Map.of();
        var args=new ArrayList<Object>();
        args.add(company);
        args.addAll(ids);
        var rows=db.rows("""
            SELECT x.task_id,l.id,l.name,l.category,l.color,l.status,l.version
            FROM task_label_links x JOIN task_labels l ON l.id=x.label_id
            WHERE l.company_id=? AND x.task_id IN (%s) ORDER BY x.task_id,l.name,l.id
            """.formatted(Db.placeholders(ids.size())),args.toArray());
        var result=new HashMap<String,List<Map<String,Object>>>();
        for(var row:rows) {
            String id=(String)row.remove("task_id");
            result.computeIfAbsent(id,key->new ArrayList<>()).add(row);
        }
        return result;
    }
}
