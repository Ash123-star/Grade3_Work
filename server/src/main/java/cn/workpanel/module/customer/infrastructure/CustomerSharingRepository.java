package cn.workpanel.module.customer.infrastructure;
import cn.workpanel.core.*;
import cn.workpanel.module.memory.application.*;
import cn.workpanel.module.memory.infrastructure.*;

import cn.workpanel.*;
import cn.workpanel.module.customer.domain.CustomerSharing;
import org.springframework.stereotype.Repository;
import java.util.*;

/** 客户分享数据访问；所有查询显式使用当前公司，变更由应用层持有客户锁。 */
@Repository
public class CustomerSharingRepository {
    private final Db db;
    private final cn.workpanel.module.organization.infrastructure.HrAdministrator administrator;
    public CustomerSharingRepository(Db db,cn.workpanel.module.organization.infrastructure.HrAdministrator administrator) {
        this.db=db;this.administrator=administrator;
    }

    public Map<String,Object> discovery(Actor a,String search,int cursor,int limit) {
        boolean all=CustomerSharing.canReadAll(a);
        String where=" FROM customers WHERE company_id=? AND status='ACTIVE' AND strpos(lower(name),lower(?))>0"+
            (all?"":" AND EXISTS (SELECT 1 FROM active_customer_owners o WHERE o.company_id=customers.company_id AND o.customer_id=customers.id AND o.user_id=?)");
        var rows=all
            ? db.rows("SELECT id,name"+where+" ORDER BY name,id LIMIT ? OFFSET ?",a.company(),search,limit,cursor)
            : db.rows("SELECT id,name"+where+" ORDER BY name,id LIMIT ? OFFSET ?",a.company(),search,a.id(),limit,cursor);
        long total=all?db.count("SELECT count(*)"+where,a.company(),search):db.count("SELECT count(*)"+where,a.company(),search,a.id());
        var page=new LinkedHashMap<String,Object>();page.put("items",rows);page.put("total",total);
        long next=(long)cursor+rows.size();page.put("nextCursor",next<total?String.valueOf(next):null);
        return page;
    }
    public Map<String,Object> takeOver(Actor a,String id,String founder,int version){
        var before=db.one("SELECT created_by,review_founder_id,version FROM customers WHERE company_id=? AND id=? FOR UPDATE",a.company(),id);
        if(db.rows("SELECT id FROM users WHERE company_id=? AND id=? AND status='ACTIVE' AND role='FOUNDER' AND NOT must_change_password FOR SHARE",a.company(),founder).isEmpty())
            throw ApiError.bad("INVALID_FOUNDER","接任人须为本公司有效创始人");
        Db.conflict(db.update("""
            UPDATE customers c SET review_founder_id=?,version=version+1,updated_at=now()
            WHERE company_id=? AND id=? AND version=? AND status='ACTIVE' AND NOT EXISTS (
                SELECT 1 FROM users u WHERE (u.company_id,u.id)=(c.company_id,c.review_founder_id)
                AND u.role='FOUNDER' AND u.status='ACTIVE' AND NOT u.must_change_password)
            """,founder,a.company(),id,version));
        // A responsibility-only change cannot invalidate a current proposal. Never rebase a stale content edit.
        db.update("""
            UPDATE review_requests SET expected_version=expected_version+1
            WHERE company_id=? AND target_id=? AND status='PENDING' AND expected_version=?
              AND (kind IN ('CUSTOMER_UPDATE','CUSTOMER_ACCESS') OR
                   (kind='CUSTOMER_ENTRY_UPDATE' AND candidate->>'changeType'='ENTRY_CREATE'))
            """,a.company(),id,version);
        return before;
    }
    public void revoke(Actor a,String id,String window){
        Db.conflict(db.update("UPDATE customer_share_windows SET revoked_at=now() WHERE company_id=? AND customer_id=? AND id=? AND revoked_at IS NULL",a.company(),id,window));
    }
    public Map<String,Object> period(Actor a,String id){
        var rows=db.rows("""
            SELECT id,starts_on AS "startsOn",ends_on AS "endsOn",used_progress IS NOT NULL AS "banquetUsed"
            FROM customer_member_periods WHERE company_id=? AND customer_id=?
            AND (now() AT TIME ZONE 'Asia/Shanghai')::date BETWEEN starts_on AND ends_on
            """,a.company(),id);
        return rows.isEmpty()?null:rows.getFirst();
    }
    public void publishDetails(Actor a,String id,String progress,String review,Map<?,?> details){
        Db.conflict(db.update("""
            UPDATE customer_progress SET details=?::jsonb,submitted_at=coalesce(
                (SELECT created_at FROM review_requests WHERE company_id=? AND id=?),clock_timestamp())
            WHERE company_id=? AND customer_id=? AND id=? AND actor_id=?
            """,db.write(details),a.company(),review,a.company(),id,progress,a.id()));
        if(details.get("banquetPeriodId")==null)return;
        if(review==null)throw ApiError.forbidden();
        if(db.update("""
            UPDATE customer_member_periods SET used_progress=?,used_at=now()
            WHERE company_id=? AND customer_id=? AND id=? AND used_progress IS NULL
                AND (now() AT TIME ZONE 'Asia/Shanghai')::date BETWEEN starts_on AND ends_on
            """,progress,a.company(),id,details.get("banquetPeriodId"))!=1)
            throw new ApiError(409,"BANQUET_UNAVAILABLE","本期宴请已使用或已失效");
        for(String recipient:administrator.inCompany(a.company()))
            db.notify(a,recipient,"BANQUET_USED",id,"banquet:"+details.get("banquetPeriodId")+":"+recipient);
        db.audit(a,"MEMBER_BANQUET_USED",id,null,Map.of("progressId",progress,"reviewId",review),"宴请报告审核通过");
    }
    public List<Map<String,Object>> plans(Actor a,int cursor,int limit){
        return db.rows("""
            SELECT id AS "progressId",customer_id AS "customerId",next_follow_up_at AS "nextFollowUpAt",
              next_follow_up_at<now() AS overdue FROM customer_personal_plans
            WHERE company_id=? AND actor_id=? ORDER BY next_follow_up_at,id LIMIT ? OFFSET ?
            """,a.company(),a.id(),limit,cursor);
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
        return readable(a,customer);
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
    public void insertWindow(Actor a,String customer,String recipient,String id,
            java.time.OffsetDateTime start,java.time.OffsetDateTime end,Set<String> resources,boolean delegable,String reason,
            boolean includeFuture){
        db.update("""
            INSERT INTO customer_share_windows(id,company_id,customer_id,recipient_id,granted_by,starts_at,ends_at,delegable,reason,include_future)
            VALUES (?,?,?,?,?,?,?,?,?,?)
            """,id,a.company(),customer,recipient,a.id(),start,end,delegable,reason,includeFuture);
        for(String resource:resources)db.update("INSERT INTO customer_share_items(window_id,resource) VALUES (?,?)",id,resource);
    }
    public List<Map<String,Object>> windows(Actor a,String customer){
        return db.rows("""
            SELECT w.id,w.recipient_id AS "recipientId",u.name AS "recipientName",w.starts_at AS "startsAt",
                w.ends_at AS "endsAt",w.revoked_at AS "revokedAt",w.reason,w.delegable,w.include_future AS "includeFuture",
                jsonb_agg(i.resource ORDER BY i.resource) AS resources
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
            INSERT INTO customer_share_windows(id,company_id,customer_id,recipient_id,granted_by,reason,starts_at,ends_at,source_request,include_future)
            SELECT ?,?,?,?,?,?,statement_timestamp(),?,?,false WHERE ?::timestamptz IS NULL OR statement_timestamp()<?
            """,window,approver.company(),customer,recipient,approver.id(),reason,end,review,end,end);
        if(added==0)throw new ApiError(409,"ACCESS_PERIOD_ENDED","申请期限已结束");
        if(!"FOUNDER".equals(approver.role()))throw ApiError.forbidden();
        for(String item:resources)db.update("INSERT INTO customer_share_items(window_id,resource) VALUES (?,?)",window,item);
    }
    public List<Map<String,Object>> grantsForFounder(Actor a,String customer) {
        return db.rows("SELECT g.recipient_id AS \"recipientId\",u.name AS \"recipientName\",u.status AS \"recipientStatus\",g.resource,g.granted_by AS \"grantedBy\",g.created_at AS \"createdAt\" FROM customer_entry_grants g JOIN users u ON u.company_id=g.company_id AND u.id=g.recipient_id WHERE g.company_id=? AND g.customer_id=? ORDER BY u.name,g.recipient_id,g.resource",a.company(),customer);
    }
}
