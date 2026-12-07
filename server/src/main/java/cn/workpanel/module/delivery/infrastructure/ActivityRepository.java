package cn.workpanel.module.delivery.infrastructure;

import cn.workpanel.core.*;
import cn.workpanel.module.delivery.domain.ActivityDraft;
import java.util.*;
import org.springframework.stereotype.Repository;

@Repository
public class ActivityRepository {
    private final Db db;
    public ActivityRepository(Db db){this.db=db;}
    private static final String COLUMNS="""
        id,activity_code AS "activityCode",kind,title,business_date::text AS "businessDate",location,description,status,
        version,import_id AS "importId"
        """;
    public void lock(Actor a){db.one("SELECT id FROM companies WHERE id=? FOR NO KEY UPDATE",a.company());}
    public Map<String,Object> get(Actor a,String id){
        return db.one("SELECT "+COLUMNS+" FROM offline_activities WHERE company_id=? AND id=?",a.company(),id);
    }
    public Map<String,Object> list(Actor a,String status,String kind,String search,int cursor,int limit){
        String where=" FROM offline_activities WHERE company_id=? AND (?='' OR status=?) AND (?='' OR kind=?) AND (strpos(lower(title),lower(?))>0 OR strpos(lower(activity_code),lower(?))>0)";
        var args=new ArrayList<Object>(List.of(a.company(),status,status,kind,kind,search,search));
        long total=db.count("SELECT count(*)"+where,args.toArray());args.add(limit);args.add(cursor);
        var items=db.rows("SELECT "+COLUMNS+where+" ORDER BY business_date DESC,id LIMIT ? OFFSET ?",args.toArray());
        var result=new LinkedHashMap<String,Object>();result.put("items",items);result.put("total",total);
        result.put("nextCursor",(long)cursor+items.size()<total?String.valueOf(cursor+items.size()):null);return result;
    }
    public boolean duplicate(Actor a,ActivityDraft d,String except){
        if(!d.status().equals("ACTIVE"))return false;
        String sql="SELECT count(*) FROM offline_activities WHERE company_id=? AND status='ACTIVE' AND id<>? AND ";
        return d.activityCode()!=null?db.count(sql+"activity_code=?",a.company(),except,d.activityCode())>0:
            db.count(sql+"activity_code IS NULL AND kind=? AND title=? AND business_date=?",a.company(),except,d.kind(),d.title(),d.businessDate())>0;
    }
    public String insert(Actor a,ActivityDraft d,String batch){
        String id=Db.id();
        db.update("INSERT INTO offline_activities(id,company_id,activity_code,kind,title,business_date,location,description,status,created_by,import_id) VALUES (?,?,?,?,?,?,?,?,?,?,?)",
            id,a.company(),d.activityCode(),d.kind(),d.title(),d.businessDate(),d.location(),d.description(),d.status(),a.id(),batch);
        return id;
    }
    public void update(Actor a,String id,ActivityDraft d,int version){
        Db.conflict(db.update("""
            UPDATE offline_activities SET activity_code=?,kind=?,title=?,business_date=?,location=?,description=?,status=?,version=version+1,updated_at=now()
            WHERE company_id=? AND id=? AND version=?
            """,d.activityCode(),d.kind(),d.title(),d.businessDate(),d.location(),d.description(),d.status(),a.company(),id,version));
    }
    public void preview(Actor a,String id,String filename,String hash,Object rows){
        db.update("INSERT INTO offline_activity_import_previews(id,company_id,actor_id,filename,file_sha256,rows) VALUES (?,?,?,?,?,?::jsonb)",id,a.company(),a.id(),filename,hash,db.write(rows));
    }
    public Map<String,Object> preview(Actor a,String id){
        return db.one("SELECT *,expires_at<=clock_timestamp() AS expired FROM offline_activity_import_previews WHERE company_id=? AND actor_id=? AND id=? FOR UPDATE",a.company(),a.id(),id);
    }
    public Optional<Map<String,Object>> prior(Actor a,String hash){
        return db.rows("SELECT id AS \"importId\",applied,skipped,true AS replayed FROM offline_activity_imports WHERE company_id=? AND file_sha256=?",a.company(),hash).stream().findFirst();
    }
    public void start(Actor a,String batch,String hash){
        db.update("INSERT INTO offline_activity_imports(company_id,id,actor_id,file_sha256) VALUES (?,?,?,?)",a.company(),batch,a.id(),hash);
    }
    public void finish(Actor a,String batch,int applied,int skipped){
        db.update("UPDATE offline_activity_imports SET applied=?,skipped=? WHERE company_id=? AND id=?",applied,skipped,a.company(),batch);
    }
    public void receipt(Actor a,String preview,Object result){
        db.update("UPDATE offline_activity_import_previews SET rows='[]',result=?::jsonb WHERE company_id=? AND actor_id=? AND id=?",db.write(result),a.company(),a.id(),preview);
    }
    public void audit(Actor a,String type,String id,Object before,Object after,String reason){db.audit(a,type,id,before,after,reason);}
}
