package cn.workpanel.module.task.infrastructure;

import cn.workpanel.core.Actor;
import cn.workpanel.core.Db;
import cn.workpanel.module.task.domain.TaskAccess;
import java.util.*;
import org.springframework.stereotype.Repository;

@Repository
public class CustomerTaskLinks {
    private final Db db;
    public CustomerTaskLinks(Db db) { this.db=db; }

    public Map<String,Object> page(Actor a,String customer,int cursor,int limit) {
        var scope=TaskAccess.scope(a);
        var args=new ArrayList<>(scope.args());
        args.add(a.company());args.add(customer);args.add(a.id());args.add(customer);
        String from=" FROM tasks t WHERE (("+scope.sql()+"""
             ) OR (t.company_id=? AND EXISTS (SELECT 1 FROM effective_customer_grants g
               WHERE g.company_id=t.company_id AND g.customer_id=? AND g.recipient_id=? AND g.resource='collection:tasks')))

             AND EXISTS (SELECT 1 FROM task_label_links link
                 JOIN task_labels l ON l.id=link.label_id AND l.company_id=link.company_id
                 WHERE link.company_id=t.company_id AND link.task_id=t.id
                 AND l.customer_id=? AND l.department_id IS NULL AND l.status='ACTIVE')
            """;
        long total=db.count("SELECT count(*)"+from,args.toArray());
        args.add(limit);args.add(cursor);
        var items=db.rows("""
            SELECT t.id,t.title,t.phase,t.deadline,
                   (SELECT u.name FROM users u WHERE u.id=t.owner_id AND u.company_id=t.company_id) AS "ownerName"
            """+from+" ORDER BY t.deadline,t.id LIMIT ? OFFSET ?",args.toArray());
        var page=new LinkedHashMap<String,Object>();
        long end=(long)cursor+items.size();
        page.put("items",items);page.put("total",total);page.put("nextCursor",end<total?String.valueOf(end):null);
        return page;
    }

    public List<Map<String,Object>> choices(Actor a,String customer) {
        return db.rows("""
            SELECT id,name,category,version,customer_id IS NOT NULL AS bound
            FROM task_labels WHERE company_id=? AND department_id IS NULL AND status='ACTIVE'
            AND (customer_id IS NULL OR customer_id=?) ORDER BY category,name,id
            """,a.company(),customer);
    }

    public void bind(Actor a,String customer,String label,int version,boolean bound) {
        Db.conflict(db.update("""
            UPDATE task_labels SET customer_id=?,version=version+1,updated_at=now()
            WHERE id=? AND company_id=? AND department_id IS NULL AND status='ACTIVE'
            AND version=? AND customer_id IS NOT DISTINCT FROM ?::text
            """,bound?customer:null,label,a.company(),version,bound?null:customer));
    }
}
