package cn.workpanel.module.customer.infrastructure;
import cn.workpanel.core.*;
import cn.workpanel.module.memory.application.*;
import cn.workpanel.module.memory.infrastructure.*;

import cn.workpanel.*;
import org.springframework.stereotype.Repository;
import java.util.*;

/** 客户分享数据访问；所有查询显式使用当前公司，变更由应用层持有客户锁。 */
@Repository
public class CustomerSharingRepository {
    private final Db db;
    public CustomerSharingRepository(Db db) { this.db=db; }

    public Map<String,Object> discovery(Actor a,String search,int cursor,int limit) {
        String where=" FROM customers WHERE company_id=? AND status='ACTIVE' AND strpos(lower(name),lower(?))>0";
        var rows=db.rows("SELECT id,name"+where+" ORDER BY name,id LIMIT ? OFFSET ?",a.company(),search,limit,cursor);
        long total=db.count("SELECT count(*)"+where,a.company(),search);
        var page=new LinkedHashMap<String,Object>();page.put("items",rows);page.put("total",total);
        long next=(long)cursor+rows.size();page.put("nextCursor",next<total?String.valueOf(next):null);
        return page;
    }
    public Map<String,Object> team(Actor a,String id) {
        return db.one("""
            SELECT coalesce(t.version,0) AS version,t.lead_id AS "leadId",l.name AS "leadName",
              t.founder_id AS "founderId",f.name AS "founderName" FROM customers c
            LEFT JOIN customer_review_teams t ON (t.company_id,t.customer_id)=(c.company_id,c.id)
            LEFT JOIN users l ON (l.company_id,l.id)=(t.company_id,t.lead_id)
            LEFT JOIN users f ON (f.company_id,f.id)=(t.company_id,t.founder_id)
            WHERE c.company_id=? AND c.id=?
            """,a.company(),id);
    }
    public void saveTeam(Actor a,String id,String lead,String founder,int version) {
        recipient(a,lead);
        if(db.rows("SELECT id FROM users WHERE company_id=? AND id=? AND role='FOUNDER' AND status='ACTIVE' AND NOT must_change_password FOR SHARE",a.company(),founder).isEmpty())
            throw ApiError.bad("INVALID_FOUNDER","授权创始人必须为本公司在职且已改密的创始人");
        db.update("""
            INSERT INTO customer_review_teams(company_id,customer_id,lead_id,founder_id,version) VALUES (?,?,?,?,?)
            ON CONFLICT(company_id,customer_id) DO UPDATE SET lead_id=excluded.lead_id,founder_id=excluded.founder_id,version=excluded.version
            """,a.company(),id,lead,founder,version+1);
    }

    public Set<String> grants(Actor a,String customer) {
        return resources(a,customer,"effective_customer_grants");
    }
    public Set<String> readable(Actor a,String customer){
        return resources(a,customer,"customer_read_grants");
    }
    public boolean assigned(Actor a,String customer){
        return db.count("SELECT count(*) FROM active_customer_owners WHERE company_id=? AND customer_id=? AND user_id=?",a.company(),customer,a.id())>0;
    }
    public Set<String> editable(Actor a,String customer) {
        return resources(a,customer,"editable_customer_grants");
    }
    private Set<String> resources(Actor a,String customer,String view) {
        var result=new HashSet<String>();
        for(var row:db.rows("SELECT resource FROM "+view+" WHERE company_id=? AND customer_id=? AND recipient_id=?",a.company(),customer,a.id()))
            result.add(Db.str(row,"resource"));
        return result;
    }
    public Map<String,Object> lock(Actor a,String id) {
        return db.one("SELECT version,status FROM customers WHERE company_id=? AND id=? FOR UPDATE",a.company(),id);
    }
    public void bump(Actor a,String id,int version) {
        Db.conflict(db.update("UPDATE customers SET version=version+1,updated_at=now() WHERE company_id=? AND id=? AND version=?",a.company(),id,version));
    }
    public List<Map<String,Object>> entries(Actor a,String customer) {
        return db.rows("SELECT id,title,content,version,actor_id AS \"actorId\",created_at AS \"createdAt\",updated_at AS \"updatedAt\" FROM customer_entries WHERE company_id=? AND customer_id=? ORDER BY created_at,id",a.company(),customer);
    }
    public Map<String,Object> save(Actor a,String customer,String id,String title,String content,int version) {
        if(version==0) {
            db.update("INSERT INTO customer_entries(id,company_id,customer_id,title,content,actor_id) VALUES (?,?,?,?,?,?)",id,a.company(),customer,title,content,a.id());
        } else {
            Db.conflict(db.update("UPDATE customer_entries SET title=?,content=?,version=version+1,updated_at=now(),actor_id=? WHERE company_id=? AND customer_id=? AND id=? AND version=?",title,content,a.id(),a.company(),customer,id,version));
        }
        return entries(a,customer).stream().filter(r->id.equals(r.get("id"))).findFirst().orElseThrow(ApiError::notFound);
    }
    public void recipient(Actor a,String user) {
        if(db.rows("SELECT id FROM users WHERE company_id=? AND id=? AND status='ACTIVE' AND NOT must_change_password FOR SHARE",a.company(),user).isEmpty())
            throw ApiError.bad("INVALID_RECIPIENT","接收人必须为同公司有效且已改密的人员");
    }
    public void replace(Actor a,String customer,String user,Set<String> resources) {
        db.update("DELETE FROM customer_entry_grants WHERE company_id=? AND customer_id=? AND recipient_id=?",a.company(),customer,user);
        for(String resource:new TreeSet<>(resources))
            db.update("INSERT INTO customer_entry_grants(company_id,customer_id,recipient_id,resource,granted_by) VALUES (?,?,?,?,?)",a.company(),customer,user,resource,a.id());
    }
    public boolean legacyAccess(Actor a,String customer) {
        return db.count("SELECT count(*) FROM customer_entry_grants WHERE company_id=? AND customer_id=? AND recipient_id=?",a.company(),customer,a.id())>0;
    }
    public void insertWindow(Actor a,String customer,String recipient,String id,
            java.time.OffsetDateTime start,java.time.OffsetDateTime end,Set<String> resources,boolean delegable,String reason){
        db.update("""
            INSERT INTO customer_share_windows(id,company_id,customer_id,recipient_id,granted_by,starts_at,ends_at,delegable,reason)
            VALUES (?,?,?,?,?,?,?,?,?)
            """,id,a.company(),customer,recipient,a.id(),start,end,delegable,reason);
        for(String resource:resources)db.update("INSERT INTO customer_share_items(window_id,resource) VALUES (?,?)",id,resource);
    }
    public List<Map<String,Object>> windows(Actor a,String customer){
        return db.rows("""
            SELECT w.id,w.recipient_id AS "recipientId",u.name AS "recipientName",w.starts_at AS "startsAt",
                w.ends_at AS "endsAt",w.reason,w.delegable,jsonb_agg(i.resource ORDER BY i.resource) AS resources
            FROM customer_share_windows w JOIN customer_share_items i ON i.window_id=w.id
            JOIN users u ON u.company_id=w.company_id AND u.id=w.recipient_id
            WHERE w.company_id=? AND w.customer_id=? GROUP BY w.id,u.name ORDER BY w.created_at DESC,w.id
            """,a.company(),customer);
    }
    public Map<String,Object> accessClock(Actor a,String customer){
        return db.one("""
            SELECT statement_timestamp() AS "accessCheckedAt",min(boundary) AS "nextAccessChangeAt" FROM customer_share_windows w
            CROSS JOIN LATERAL (VALUES (w.starts_at),(w.ends_at)) AS t(boundary)
            WHERE w.company_id=? AND w.customer_id=? AND w.recipient_id=? AND boundary>statement_timestamp()
            """,a.company(),customer,a.id());
    }
    public boolean accessPending(Actor a,String customer){
        return db.count("SELECT count(*) FROM review_requests WHERE company_id=? AND target_id=? AND applicant_id=? AND kind='CUSTOMER_ACCESS' AND status='PENDING'",a.company(),customer,a.id())!=0;
    }
    public boolean future(java.time.OffsetDateTime end){
        return Boolean.TRUE.equals(db.one("SELECT ?::timestamptz>statement_timestamp() AS future",end).get("future"));
    }
    public void approveAccess(Actor approver,String customer,String recipient,String review,String reason,Set<String> resources,java.time.OffsetDateTime end){
        String window=Db.id();
        int added=db.update("""
            INSERT INTO customer_share_windows(id,company_id,customer_id,recipient_id,granted_by,reason,starts_at,ends_at,source_request)
            SELECT ?,?,?,?,?,?,statement_timestamp(),?,? WHERE ?::timestamptz IS NULL OR statement_timestamp()<?
            """,window,approver.company(),customer,recipient,approver.id(),reason,end,review,end,end);
        if(added==0)throw new ApiError(409,"ACCESS_PERIOD_ENDED","申请期限已结束");
        for(String item:resources){
            if("FOUNDER".equals(approver.role()))db.update("INSERT INTO customer_share_items(window_id,resource) VALUES (?,?)",window,item);
            else if(db.update("""
                INSERT INTO customer_share_items(window_id,resource,parent_window)
                SELECT ?,?,source FROM customer_delegation_source(?,?,?,?,?::timestamptz) source WHERE source IS NOT NULL
                """,window,item,approver.company(),customer,approver.id(),item,end)!=1)throw ApiError.forbidden();
        }
    }
    public List<Map<String,Object>> grantsForFounder(Actor a,String customer) {
        return db.rows("SELECT g.recipient_id AS \"recipientId\",u.name AS \"recipientName\",u.status AS \"recipientStatus\",g.resource,g.granted_by AS \"grantedBy\",g.created_at AS \"createdAt\" FROM customer_entry_grants g JOIN users u ON u.company_id=g.company_id AND u.id=g.recipient_id WHERE g.company_id=? AND g.customer_id=? ORDER BY u.name,g.recipient_id,g.resource",a.company(),customer);
    }
    public List<String> visibleCustomers(Actor a) {
        return db.rows("SELECT DISTINCT customer_id FROM effective_customer_grants WHERE company_id=? AND recipient_id=? ORDER BY customer_id",a.company(),a.id())
            .stream().map(r->Db.str(r,"customer_id")).toList();
    }
}
