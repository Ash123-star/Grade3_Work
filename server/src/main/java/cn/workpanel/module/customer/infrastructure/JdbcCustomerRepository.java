package cn.workpanel.module.customer.infrastructure;
import cn.workpanel.core.*;
import cn.workpanel.module.memory.application.*;
import cn.workpanel.module.memory.infrastructure.*;

import cn.workpanel.*;
import cn.workpanel.module.customer.domain.*;
import org.springframework.stereotype.Repository;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;

@Repository
public class JdbcCustomerRepository implements CustomerRepository {
    private final Db db;
    public JdbcCustomerRepository(Db db) { this.db=db; }
    private static final String PROFILE="""
        id,kind,name,phone,email,external_id,note,status,version,created_at,updated_at,owner_id,last_follow_up_at,
        gender,birth_date,wechat,address,credit_code,industry,company_scale,website,company_profile,source,tier,lifecycle_stage,tags,
        (SELECT jsonb_agg(jsonb_build_object('id',u.id,'name',u.name,'title',u.job_title,
            'position',u.business_position,'role',u.role) ORDER BY o.position)
         FROM customer_owners o JOIN users u ON (u.company_id,u.id)=(o.company_id,o.user_id)
         WHERE (o.company_id,o.customer_id)=(customers.company_id,customers.id)) owners
        """;
    private static final String OWNER_SEARCH="EXISTS (SELECT 1 FROM customer_owners o JOIN users u ON (u.company_id,u.id)=(o.company_id,o.user_id) WHERE (o.company_id,o.customer_id)=(customers.company_id,customers.id) AND u.name ILIKE ?)";
    private static final String CUSTOMER=PROFILE+",contacts";

    @Override public Actor current(Actor actor) { return Actor.from(db.one("SELECT * FROM users WHERE id=? AND company_id=?",actor.id(),actor.company())); }

    @Override public Map<String,Object> list(Actor a,String search,String kind,int cursor,int limit) {
        var where=new StringBuilder("company_id=?");
        var args=new ArrayList<Object>(); args.add(a.company());
        if(kind!=null&&!kind.isBlank()) { where.append(" AND kind=?"); args.add(kind); }
        if(search!=null&&!search.isBlank()) {
            where.append(" AND (name ILIKE ? OR phone ILIKE ? OR email ILIKE ? OR external_id ILIKE ?"
                +" OR "+OWNER_SEARCH+")");
            String like="%"+search.replace("\\","\\\\").replace("%","\\%").replace("_","\\_")+"%";
            args.addAll(List.of(like,like,like,like,like));
        }
        long total=db.count("SELECT count(*) FROM customers WHERE "+where,args.toArray());
        var pageArgs=new ArrayList<>(args); pageArgs.add(limit+1); pageArgs.add(cursor);
        var rows=db.rows("SELECT "+PROFILE+" FROM customers WHERE "+where+" ORDER BY created_at DESC,id LIMIT ? OFFSET ?",pageArgs.toArray());
        boolean more=rows.size()>limit;
        var items=rows.stream().limit(limit).map(JdbcCustomerRepository::customer).toList();
        var result=new LinkedHashMap<String,Object>();
        result.put("items",items); result.put("total",total); result.put("nextCursor",more?String.valueOf(cursor+limit):null);
        return result;
    }

    @Override public Map<String,Object> get(Actor a,String id) {
        return customer(db.one("SELECT "+CUSTOMER+" FROM customers WHERE company_id=? AND id=?",a.company(),id));
    }

    @Override public Map<String,Object> directory(Actor a,String search,String kind,Map<String,String> filters,int cursor,int limit) {
        boolean readAll=CustomerSharing.canReadAll(a);
        var args=new ArrayList<Object>();
        String from=" FROM customers ";
        if(!readAll){
            from+=" JOIN (SELECT customer_id,jsonb_agg(resource) AS grants FROM customer_read_grants WHERE company_id=? AND recipient_id=? GROUP BY customer_id) g ON g.customer_id=customers.id ";
            args.add(a.company());args.add(a.id());
        }
        var where=new StringBuilder(" WHERE customers.company_id=?");args.add(a.company());
        java.util.function.Function<String,String> granted=k->readAll?"TRUE":"jsonb_exists(g.grants,'field:"+k+"')";
        var exact=new LinkedHashMap<>(filters);exact.put("kind",kind);
        for(var e:exact.entrySet()){
            String key=e.getKey(),value=e.getValue();if(value.isEmpty())continue;
            if(key.equals("sort"))continue;
            if(key.equals("ownerId")&&!readAll)throw ApiError.forbidden();
            String column=switch(key){case "kind","tier","source","status"->key;case "lifecycleStage"->"lifecycle_stage";case "ownerId"->"owner_id";case "silentDays"->"last_follow_up_at";case "tag"->"tags";default->throw ApiError.bad("INVALID_FILTER","未知筛选条件");};
            String field=key.equals("silentDays")?"lastFollowUpAt":key.equals("tag")?"tags":key;
            where.append(" AND ").append(granted.apply(field)).append(" AND ");
            if(key.equals("ownerId")){
                where.append("EXISTS (SELECT 1 FROM customer_owners o WHERE (o.company_id,o.customer_id)=(customers.company_id,customers.id) AND o.user_id=?)");
                args.add(value);
            }else if(key.equals("silentDays")){
                if(!value.matches("[1-9][0-9]{0,3}"))throw ApiError.bad("INVALID_FILTER","沉默天数无效");
                where.append("coalesce(last_follow_up_at,created_at)<=now()-? * interval '1 day'");args.add(Integer.parseInt(value));
            }else if(key.equals("tag")){where.append("jsonb_exists(tags,?)");args.add(value);}
            else{
                if(CustomerProfileFields.ENUMS.containsKey(key)&&!CustomerProfileFields.ENUMS.get(key).contains(value)||
                    key.equals("status")&&!Set.of("ACTIVE","ARCHIVED").contains(value))throw ApiError.bad("INVALID_FILTER","筛选值无效");
                where.append(column).append("=?");args.add(value);
            }
        }
        if(!search.isBlank()){
            String like="%"+search.replace("\\","\\\\").replace("%","\\%").replace("_","\\_")+"%";
            var predicates=new StringJoiner(" OR "," AND (",")");
            predicates.add("("+granted.apply("ownerName")+" AND "+OWNER_SEARCH+")");args.add(like);
            for(String key:List.of("name","phone","email","externalId","note","wechat","address","industry","creditCode","tags")){
                String col=switch(key){case "externalId"->"external_id";case "creditCode"->"credit_code";case "tags"->"tags::text";default->key;};
                predicates.add("("+granted.apply(key)+" AND "+col+" ILIKE ?)");args.add(like);
            }
            predicates.add("EXISTS (SELECT 1 FROM customer_entries e WHERE e.company_id=customers.company_id AND e.customer_id=customers.id AND "+
                (readAll?"TRUE":"(jsonb_exists(g.grants,'collection:entries') OR jsonb_exists(g.grants,'entry:'||e.id))")+" AND (e.title ILIKE ? OR e.content ILIKE ?))");args.add(like);args.add(like);
            predicates.add("EXISTS (SELECT 1 FROM jsonb_array_elements(contacts) c WHERE ("+granted.apply("contacts")+
                (readAll?"":" OR jsonb_exists(g.grants,'contact:'||(c->>'id'))")+") AND c::text ILIKE ?)");args.add(like);
            where.append(predicates);
        }
        String order=switch(filters.getOrDefault("sort","updatedAt")){
            case "","updatedAt"->readAll?"updated_at DESC,id":"id";
            case "lastFollowUpAt"->"CASE WHEN "+granted.apply("lastFollowUpAt")+" THEN last_follow_up_at END DESC NULLS LAST,id";
            default->throw ApiError.bad("INVALID_FILTER","排序无效");};
        long total=db.count("SELECT count(*)"+from+where,args.toArray());
        args.add(limit);args.add(cursor);
        var items=db.rows("SELECT "+(readAll?PROFILE:CUSTOMER+",g.grants")+from+where+" ORDER BY "+order+" LIMIT ? OFFSET ?",args.toArray())
            .stream().map(row->{var profile=customer(row);if(readAll)return profile;
                var resources=new HashSet<String>();((List<?>)row.get("grants")).forEach(k->resources.add(k.toString()));
                return CustomerSharing.project(profile,resources);}).toList();
        var result=new LinkedHashMap<String,Object>();result.put("items",items);result.put("total",total);
        result.put("nextCursor",(long)cursor+limit<total?String.valueOf((long)cursor+limit):null);return result;
    }

    @Override public Map<String,Object> lock(Actor a,String id) {
        return db.one("SELECT status FROM customers WHERE company_id=? AND id=? FOR UPDATE",a.company(),id);
    }

    @Override public Map<String,Object> byExternal(Actor a,String externalId) {
        return customer(db.one("SELECT "+CUSTOMER+" FROM customers WHERE company_id=? AND external_id=?",a.company(),externalId));
    }

    @Override public void lockProfileWrites(Actor a) {
        db.one("SELECT pg_advisory_xact_lock(hashtextextended(?,0))","customer-profile:"+a.company());
    }

    @Override public boolean hasSimilarActiveProfile(Actor a,CustomerDraft d) {
        return !db.rows("""
            SELECT 1 FROM customers WHERE company_id=? AND status='ACTIVE'
              AND ((kind=? AND lower(name)=lower(?)) OR (?<>'' AND phone=?) OR (?<>'' AND lower(email)=lower(?)) OR credit_code=?)
            LIMIT 1
            """,a.company(),d.kind(),d.name(),d.phone(),d.phone(),d.email(),d.email(),d.profile().get("creditCode")).isEmpty();
    }

    @Override public void requireActiveOwners(Actor a,List<String> ids) {
        if(ids.isEmpty())return;
        var args=new ArrayList<>(ids);args.addFirst(a.company());
        if(db.rows("SELECT id FROM users WHERE company_id=? AND id IN ("+Db.placeholders(ids.size())+") AND status='ACTIVE' ORDER BY id FOR SHARE",args.toArray()).size()!=ids.size())
            throw ApiError.bad("INVALID_EMPLOYEE","业务负责人不是本公司在职员工");
    }

    @Override public Map<String,Object> create(Actor a,CustomerDraft d,List<CustomerDraft.Contact> contacts) {
        String id="cus_"+Db.id();
        db.update("""
            INSERT INTO customers(id,company_id,kind,name,phone,email,external_id,note,status,version,owner_id,contacts)
            VALUES (?,?,?,?,?,?,?,?,'ACTIVE',1,?,?::jsonb)
            """,id,a.company(),d.kind(),d.name(),d.phone(),d.email(),d.externalId(),d.note(),d.ownerId(),db.write(contacts));
        writeExtensions(a,id,d);
        return get(a,id);
    }

    @Override public Map<String,Object> update(Actor a,String id,CustomerDraft d,List<CustomerDraft.Contact> contacts) {
        Db.conflict(db.update("""
            UPDATE customers SET kind=?,name=?,phone=?,email=?,external_id=?,note=?,status=?,version=version+1,updated_at=now(),
                owner_id=CASE WHEN ? THEN ? ELSE owner_id END,contacts=COALESCE(?::jsonb,contacts)
            WHERE company_id=? AND id=? AND version=?
            """,d.kind(),d.name(),d.phone(),d.email(),d.externalId(),d.note(),d.status(),d.ownerProvided(),d.ownerId(),
            contacts==null?null:db.write(contacts),a.company(),id,d.version()));
        writeExtensions(a,id,d);
        if(contacts!=null) db.update("""
            DELETE FROM customer_entry_grants g WHERE company_id=? AND customer_id=? AND resource LIKE 'contact:%'
            AND NOT EXISTS (SELECT 1 FROM customers c,jsonb_array_elements(c.contacts) contact
                            WHERE c.company_id=g.company_id AND c.id=g.customer_id AND g.resource='contact:'||(contact->>'id'))
            """,a.company(),id);
        return get(a,id);
    }
    private void writeExtensions(Actor a,String id,CustomerDraft d) {
        if(d.ownerProvided()){
            db.update("DELETE FROM customer_owners WHERE company_id=? AND customer_id=?",a.company(),id);
            int position=0;
            for(String owner:d.ownerIds())db.update("INSERT INTO customer_owners(company_id,customer_id,user_id,position,assigned_by) VALUES (?,?,?,?,?)",
                a.company(),id,owner,position++,a.id());
        }
        if(d.profile().isEmpty())return;
        var columns=new StringJoiner(",");var args=new ArrayList<Object>();
        d.profile().forEach((key,value)->{
            columns.add(CustomerProfileFields.COLUMNS.get(key)+"="+switch(key){case "tags"->"?::jsonb";case "birthDate"->"?::date";default->"?";});
            args.add(key.equals("tags")?db.write(value):value);
        });
        args.add(a.company());args.add(id);
        db.update("UPDATE customers SET "+columns+" WHERE company_id=? AND id=?",args.toArray());
    }

    @Override public Map<String,Object> membership(Actor a,String customerId) {
        var rows=db.rows("SELECT * FROM customer_memberships WHERE company_id=? AND customer_id=?",a.company(),customerId);
        return rows.isEmpty()?null:membership(rows.getFirst());
    }

    @Override public Map<String,Object> upsertMembership(Actor a,String customerId,MembershipDraft d) {
        var existing=db.rows("SELECT * FROM customer_memberships WHERE company_id=? AND customer_id=?",a.company(),customerId);
        if(existing.isEmpty()) {
            db.update("INSERT INTO customer_memberships(customer_id,company_id,mall_member_id,level,joined_at,expires_at,status,version) VALUES (?,?,?,?,?,?,?,1)",
                customerId,a.company(),d.mallMemberId(),d.level(),d.joinedAt(),d.expiresAt(),d.status());
        } else {
            Db.conflict(db.update("UPDATE customer_memberships SET mall_member_id=?,level=?,joined_at=?,expires_at=?,status=?,version=version+1,updated_at=now() WHERE company_id=? AND customer_id=? AND version=?",
                d.mallMemberId(),d.level(),d.joinedAt(),d.expiresAt(),d.status(),a.company(),customerId,d.version()));
        }
        return membership(a,customerId);
    }

    @Override public List<Map<String,Object>> benefits(Actor a,String customerId) {
        return db.rows("SELECT * FROM customer_benefits WHERE company_id=? AND customer_id=? ORDER BY valid_to DESC,id",a.company(),customerId)
            .stream().map(JdbcCustomerRepository::benefit).toList();
    }

    @Override public Map<String,Object> createBenefit(Actor a,String customerId,BenefitDraft d) {
        String id="ben_"+Db.id();
        db.update("INSERT INTO customer_benefits(id,company_id,customer_id,kind,name,valid_from,valid_to,max_uses,status,version) VALUES (?,?,?,?,?,?,?,?,?,1)",
            id,a.company(),customerId,d.kind(),d.name(),d.validFrom(),d.validTo(),d.maxUses(),"ACTIVE");
        return benefit(db.one("SELECT * FROM customer_benefits WHERE company_id=? AND id=?",a.company(),id));
    }

    @Override public Map<String,Object> benefit(Actor a,String customerId,String benefitId,boolean lock) {
        return benefit(db.one("SELECT * FROM customer_benefits WHERE company_id=? AND customer_id=? AND id=?"+(lock?" FOR UPDATE":""),a.company(),customerId,benefitId));
    }

    @Override public RedemptionReceipt redemptionByKey(Actor a,String benefitId,String eventKey) {
        var rows=db.rows("SELECT * FROM customer_benefit_redemptions WHERE company_id=? AND benefit_id=? AND event_key=?",a.company(),benefitId,eventKey);
        return rows.isEmpty()?null:receipt(rows.getFirst());
    }

    @Override public List<Map<String,Object>> redemptions(Actor a,String benefitId) {
        return db.rows("SELECT * FROM customer_benefit_redemptions WHERE company_id=? AND benefit_id=? ORDER BY redeemed_at DESC,id",a.company(),benefitId)
            .stream().map(JdbcCustomerRepository::redemption).toList();
    }

    @Override public RedemptionReceipt insertRedemption(Actor a,String customerId,String benefitId,String eventKey,String note,long used,Long remaining) {
        String id="red_"+Db.id();
        return receipt(db.one("""
            INSERT INTO customer_benefit_redemptions
                (id,company_id,benefit_id,customer_id,event_key,note,used_at_redemption,remaining_at_redemption)
            VALUES (?,?,?,?,?,?,?,?) RETURNING *
            """,id,a.company(),benefitId,customerId,eventKey,note,used,remaining));
    }

    @Override public long redemptionCount(Actor a,String benefitId) {
        return db.count("SELECT count(*) FROM customer_benefit_redemptions WHERE company_id=? AND benefit_id=?",a.company(),benefitId);
    }

    private static final String PROGRESS="""
        SELECT p.*,u.name actor_name,u.job_title,u.business_position,u.role,b.name approved_by_name
        FROM customer_progress p LEFT JOIN users u ON (u.company_id,u.id)=(p.company_id,p.actor_id)
        LEFT JOIN users b ON (b.company_id,b.id)=(p.company_id,p.approved_by)
        WHERE p.company_id=? AND p.customer_id=?
        """;
    @Override public List<Map<String,Object>> progress(Actor a,String customerId) {
        return db.rows(PROGRESS+" ORDER BY p.created_at DESC,p.id",a.company(),customerId)
            .stream().map(JdbcCustomerRepository::progress).toList();
    }

    @Override public List<Map<String,Object>> pendingProgress(Actor a,String customerId) {
        var rows=db.rows("""
            SELECT r.id AS "reviewId",r.target_id AS "customerId",r.applicant_id AS "actorId",u.name AS "actorName",
                u.role,u.business_position,u.job_title,r.status,r.created_at AS "createdAt",r.candidate->>'stage' stage,
                r.candidate->>'note' note,r.candidate->>'followUpType' AS "followUpType",
                r.candidate->>'nextFollowUpAt' AS "nextFollowUpAt",r.candidate->'attachments' attachments,
                s.reviewer_id AS "reviewerId",b.name AS "reviewerName",s.reason AS "rejectReason"
            FROM review_requests r JOIN users u ON (u.company_id,u.id)=(r.company_id,r.applicant_id)
            LEFT JOIN LATERAL (SELECT * FROM review_steps WHERE request_id=r.id AND state=r.status ORDER BY position DESC LIMIT 1) s ON true
            LEFT JOIN users b ON (b.company_id,b.id)=(r.company_id,s.reviewer_id)
            WHERE r.company_id=? AND r.target_id=? AND r.kind='CUSTOMER_FOLLOWUP' AND (? OR r.applicant_id=?)
              AND (r.status='PENDING' OR (r.status='REJECTED' AND s.decided_at>=now()-interval '30 days'))
            ORDER BY r.created_at DESC,r.id
            """,a.company(),customerId,CustomerSharing.founder(a),a.id());
        rows.forEach(row->row.put("actorPosition",EmployeePosition.label(row.remove("job_title"),row.remove("business_position"),row.remove("role"))));
        return rows;
    }

    @Override public Map<String,Object> addProgress(Actor a,String customerId,String stage,String note,String type,OffsetDateTime next,String review,String approver) {
        String id="prg_"+Db.id();
        db.update("""
            INSERT INTO customer_progress(id,company_id,customer_id,stage,note,actor_id,follow_up_type,next_follow_up_at,review_request_id,approved_by,approved_at)
            VALUES (?,?,?,?,?,?,?,?,?,?,CASE WHEN ? THEN now() END)
            """,id,a.company(),customerId,stage,note,a.id(),type,next,review,approver,review!=null);
        db.update("UPDATE customers SET last_follow_up_at=greatest(last_follow_up_at,(SELECT created_at FROM customer_progress WHERE company_id=? AND id=?)) WHERE company_id=? AND id=?",a.company(),id,a.company(),customerId);
        return progressEntry(a,customerId,id);
    }

    @Override public Map<String,Object> progressEntry(Actor a,String customerId,String progressId) {
        return progress(db.one(PROGRESS+" AND p.id=?",
            a.company(),customerId,progressId));
    }

    @Override public void audit(Actor a,String type,String id,Object before,Object after,String reason) {
        db.audit(a,type,id,before,after,reason);
    }

    private static Map<String,Object> customer(Map<String,Object> r) {
        var m=new LinkedHashMap<String,Object>();
        m.put("id",Db.str(r,"id")); m.put("kind",Db.str(r,"kind")); m.put("name",Db.str(r,"name"));
        m.put("phone",Db.str(r,"phone")); m.put("email",Db.str(r,"email"));
        m.put("externalId",r.get("external_id")); m.put("note",Db.str(r,"note"));
        m.put("status",Db.str(r,"status")); m.put("version",((Number)r.get("version")).intValue());
        List<?> raw=r.get("owners") instanceof List<?> list?list:List.of();
        var owners=raw.stream().map(item->{
            var u=(Map<?,?>)item;
            return Map.of("id",u.get("id").toString(),"name",u.get("name").toString(),
                "positionLabel",EmployeePosition.label(u.get("title"),u.get("position"),u.get("role")));
        }).toList();
        m.put("owners",owners);m.put("ownerIds",owners.stream().map(u->u.get("id")).toList());
        m.put("ownerId",r.get("owner_id"));m.put("ownerName",owners.isEmpty()?null:String.join("、",owners.stream().map(u->u.get("name")).toList()));
        CustomerProfileFields.COLUMNS.forEach((key,column)->m.put(key,key.equals("birthDate")?date(r.get(column)):r.get(column)));
        m.put("lastFollowUpAt",instant(r.get("last_follow_up_at")));
        if(r.containsKey("contacts")) m.put("contacts",r.get("contacts"));
        m.put("createdAt",instant(r.get("created_at"))); m.put("updatedAt",instant(r.get("updated_at")));
        return m;
    }
    private static Map<String,Object> membership(Map<String,Object> r) {
        var m=new LinkedHashMap<String,Object>();
        m.put("customerId",Db.str(r,"customer_id")); m.put("mallMemberId",Db.str(r,"mall_member_id"));
        m.put("level",Db.str(r,"level")); m.put("joinedAt",date(r.get("joined_at"))); m.put("expiresAt",date(r.get("expires_at")));
        m.put("status",Db.str(r,"status")); m.put("version",((Number)r.get("version")).intValue());
        m.put("updatedAt",instant(r.get("updated_at")));
        return m;
    }
    private static Map<String,Object> benefit(Map<String,Object> r) {
        var m=new LinkedHashMap<String,Object>();
        m.put("id",Db.str(r,"id")); m.put("customerId",Db.str(r,"customer_id")); m.put("kind",Db.str(r,"kind"));
        m.put("name",Db.str(r,"name")); m.put("validFrom",date(r.get("valid_from"))); m.put("validTo",date(r.get("valid_to")));
        m.put("maxUses",r.get("max_uses")==null?null:((Number)r.get("max_uses")).intValue());
        m.put("status",Db.str(r,"status")); m.put("version",((Number)r.get("version")).intValue());
        m.put("createdAt",instant(r.get("created_at"))); m.put("updatedAt",instant(r.get("updated_at")));
        return m;
    }
    private static Map<String,Object> redemption(Map<String,Object> r) {
        var m=new LinkedHashMap<String,Object>();
        m.put("id",Db.str(r,"id")); m.put("benefitId",Db.str(r,"benefit_id")); m.put("customerId",Db.str(r,"customer_id"));
        m.put("eventKey",Db.str(r,"event_key")); m.put("note",Db.str(r,"note")); m.put("redeemedAt",instant(r.get("redeemed_at")));
        return m;
    }
    private static RedemptionReceipt receipt(Map<String,Object> r) {
        return new RedemptionReceipt(redemption(r),((Number)r.get("used_at_redemption")).longValue(),
            r.get("remaining_at_redemption") instanceof Number remaining?remaining.longValue():null);
    }
    private static Map<String,Object> progress(Map<String,Object> r) {
        var m=new LinkedHashMap<String,Object>();
        m.put("id",Db.str(r,"id")); m.put("customerId",Db.str(r,"customer_id")); m.put("stage",Db.str(r,"stage"));
        m.put("note",Db.str(r,"note")); m.put("actorId",Db.str(r,"actor_id")); m.put("createdAt",instant(r.get("created_at")));
        m.put("followUpType",r.get("follow_up_type"));m.put("nextFollowUpAt",instant(r.get("next_follow_up_at")));
        m.put("actorName",r.get("actor_name"));m.put("actorPosition",EmployeePosition.label(r.get("job_title"),r.get("business_position"),r.get("role")));
        m.put("reviewRequestId",r.get("review_request_id"));m.put("approvedBy",r.get("approved_by"));
        m.put("approvedByName",r.get("approved_by_name"));m.put("approvedAt",instant(r.get("approved_at")));
        return m;
    }
    private static String date(Object value) { return value==null?null:value.toString(); }
    private static Instant instant(Object value) { return value==null?null:((Timestamp)value).toInstant(); }
}
