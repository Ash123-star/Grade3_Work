package cn.workpanel.module.delivery.infrastructure;

import cn.workpanel.core.*;
import java.util.*;
import org.springframework.stereotype.Repository;

@Repository
public class ActivityParticipationRepository {
    private final Db db;
    public ActivityParticipationRepository(Db db){this.db=db;}

    public Map<String,Object> activity(Actor a,String id,boolean lock){
        return db.one("SELECT id,kind,status,version FROM offline_activities WHERE company_id=? AND id=?"
                +(lock?" FOR SHARE":""),a.company(),id);
    }

    public Map<String,Object> page(Actor a,String id,String kind,String group,String search,int offset,int limit){
        var args=new ArrayList<Object>();
        args.add(a.company());
        args.add(group.equals("unlinked")?kind:id);
        String query=switch(group){
            case "customers" -> """
                SELECT c.id,c.name,count(*) AS "recordCount" FROM offline_deliveries d
                JOIN customers c ON (c.company_id,c.id)=(d.company_id,d.customer_id)
                WHERE d.company_id=? AND d.activity_id=? GROUP BY c.id,c.name
                """;
            case "employees" -> """
                WITH records AS (SELECT id,company_id,owner_id FROM offline_deliveries WHERE company_id=? AND activity_id=?),
                staff AS (
                    SELECT company_id,id,owner_id AS employee_id,true AS responsible FROM records UNION ALL
                    SELECT p.company_id,p.delivery_id,p.employee_id,false FROM offline_delivery_participants p
                    JOIN records d ON (d.company_id,d.id)=(p.company_id,p.delivery_id)
                )
                SELECT u.id,u.name,bool_or(s.responsible) AS responsible,bool_or(NOT s.responsible) AS collaborator,
                    count(DISTINCT s.id) AS "recordCount" FROM staff s
                JOIN users u ON (u.company_id,u.id)=(s.company_id,s.employee_id) GROUP BY u.id,u.name
                """;
            case "unlinked" -> """
                SELECT d.id,c.name,d.title,d.business_date::text AS "businessDate",d.version FROM offline_deliveries d
                JOIN customers c ON (c.company_id,c.id)=(d.company_id,d.customer_id)
                WHERE d.company_id=? AND d.kind=? AND d.activity_id IS NULL AND NOT EXISTS
                (SELECT 1 FROM review_requests r WHERE r.company_id=d.company_id AND r.target_id=d.id
                 AND r.kind='OFFLINE_DELIVERY' AND r.status='PENDING')
                """;
            default -> throw ApiError.bad("INVALID_FILTER","未知参与名单类型");
        };
        String from=" FROM ("+query+") q WHERE strpos(lower(name),lower(?))>0";
        args.add(search);
        if(group.equals("unlinked")){from+=" OR strpos(lower(title),lower(?))>0";args.add(search);}
        long total=db.count("SELECT count(*)"+from,args.toArray());
        args.add(limit);args.add(offset);
        String order=group.equals("unlinked")?"\"businessDate\" DESC,id":"name,id";
        var items=db.rows("SELECT *"+from+" ORDER BY "+order+" LIMIT ? OFFSET ?",args.toArray());
        var result=new LinkedHashMap<String,Object>();
        long next=(long)offset+items.size();
        result.put("items",items);result.put("total",total);
        result.put("nextCursor",next<total?Long.toString(next):null);
        return result;
    }

    public void attach(Actor a,String activity,String kind,String id,int version,String reason){
        var row=db.one("SELECT kind,version,activity_id FROM offline_deliveries WHERE company_id=? AND id=? FOR UPDATE",a.company(),id);
        if(!row.get("kind").equals(kind) || row.get("activity_id")!=null || !row.get("version").equals(version))
            throw ApiError.conflict();
        if(db.count("SELECT count(*) FROM review_requests WHERE company_id=? AND kind='OFFLINE_DELIVERY' AND target_id=? AND status='PENDING'",a.company(),id)>0)
            throw new ApiError(409,"DELIVERY_REVIEW_PENDING","该记录已有待审申请");
        Db.conflict(db.update("UPDATE offline_deliveries SET activity_id=?,version=version+1 WHERE company_id=? AND id=? AND version=?",
                activity,a.company(),id,version));
        db.audit(a,"OFFLINE_ACTIVITY_LINKED",id,Map.of("version",version),Map.of("activityId",activity,"version",version+1),reason);
    }
}
