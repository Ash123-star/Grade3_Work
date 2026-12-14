package cn.workpanel.module.commerce.infrastructure;

import cn.workpanel.core.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Repository;

@Repository
public class MemberValueRepository {
    private final Db db;
    public MemberValueRepository(Db db){this.db=db;}
    public void requireDelivery(Actor a,String customer,String delivery){
        db.one("""
            SELECT d.id FROM offline_deliveries d WHERE d.company_id=? AND d.customer_id=? AND d.id=?
            AND (owner_id=? OR ? IN ('ADMIN','FOUNDER') OR EXISTS (
                SELECT 1 FROM offline_delivery_participants p WHERE p.company_id=d.company_id
                AND p.delivery_id=d.id AND p.employee_id=?))
            AND (NOT d.customer_scoped OR ?='FOUNDER' OR EXISTS (
                SELECT 1 FROM customer_participation_readers g WHERE g.company_id=d.company_id
                AND g.customer_id=d.customer_id AND g.recipient_id=?)) FOR SHARE OF d
            """,a.company(),customer,delivery,a.id(),a.role(),a.id(),a.role(),a.id());
    }
    public void linkDelivery(Actor a,String customer,String delivery,String entry){
        if(db.update("""
            INSERT INTO member_delivery_debits(company_id,customer_id,delivery_id,entry_id)
            VALUES (?,?,?,?) ON CONFLICT(company_id,delivery_id) WHERE reversal_id IS NULL DO NOTHING
            """,a.company(),customer,delivery,entry)!=1)
            throw new ApiError(409,"DELIVERY_ALREADY_DEBITED","该服务已有未冲正消费");
    }
    public void reverseDelivery(Actor a,String customer,String debit,String reversal){
        db.update("""
            UPDATE member_delivery_debits SET reversal_id=?
            WHERE company_id=? AND customer_id=? AND entry_id=? AND reversal_id IS NULL
            """,reversal,a.company(),customer,debit);
    }
    public void lockCustomer(Actor a,String customer){
        var row=db.one("SELECT status FROM customers WHERE company_id=? AND id=? FOR UPDATE",a.company(),customer);
        if(!"ACTIVE".equals(row.get("status")))throw new ApiError(409,"CUSTOMER_ARCHIVED","客户已归档");
    }
    public void lockImport(Actor a){
        db.one("SELECT pg_advisory_xact_lock(hashtextextended(?,0))","member-value-import:"+a.company());
    }
    public boolean createAccount(Actor a,String customer,LocalDate end){
        return db.update("INSERT INTO member_value_accounts VALUES (?,?,?) ON CONFLICT DO NOTHING",a.company(),customer,end)==1;
    }
    public String source(Actor a,String customer,String sha,String note,Object rows,Object decisions,BigDecimal reported){
        String id=Db.id();
        db.update("""
            INSERT INTO member_value_sources(id,company_id,customer_id,sha256,actor_id,cutoff_note,source_rows,decisions,reported_used)
            VALUES (?,?,?,?,?,?,?::jsonb,?::jsonb,?)
            """,id,a.company(),customer,sha,a.id(),note,db.write(rows),db.write(decisions),reported);
        return id;
    }
    public List<Map<String,Object>> previousSource(Actor a,String customer,String sha,Object decisions){
        return db.rows("SELECT id,decisions=?::jsonb AS same FROM member_value_sources WHERE company_id=? AND customer_id=? AND sha256=?",
            db.write(decisions),a.company(),customer,sha);
    }
    public List<Map<String,Object>> findOrder(Actor a,String no){
        return db.rows("SELECT customer_id,order_hash FROM member_value_entries WHERE company_id=? AND order_no=?",a.company(),no);
    }
    public Map<String,Object> summary(Actor a,String customer){
        return findSummary(a,customer).orElseThrow(ApiError::notFound);
    }
    private static final String ACCOUNT_TOTALS="""
        SELECT coalesce(sum(amount) FILTER (WHERE kind='CREDIT'),0.00) AS total,
          count(*) FILTER (WHERE kind='CREDIT') AS orders,
          count(*) FILTER (WHERE kind='DEBIT' OR (kind='OPENING_USED' AND amount>0)) AS activities,
          coalesce(sum(CASE WHEN kind IN ('OPENING_USED','DEBIT') THEN amount WHEN kind='REVERSAL' THEN -amount ELSE 0.00 END),0.00) AS used
        FROM member_value_entries e WHERE (e.company_id,e.customer_id)=(s.company_id,s.customer_id)
        """;
    public Optional<Map<String,Object>> findSummary(Actor a,String customer){
        return db.rows("""
            SELECT s.customer_id AS "customerId",s.expires_on::text AS "expiresOn",v.total::text AS "total",
                v.used::text AS "used",(v.total-v.used)::text AS "balance" FROM member_value_accounts s
            CROSS JOIN LATERAL (
            """+ACCOUNT_TOTALS+") v WHERE s.company_id=? AND s.customer_id=?",a.company(),customer).stream().findFirst();
    }
    private static final String FROM_CUSTOMERS="""
            FROM customers c
            LEFT JOIN member_value_accounts s ON (s.company_id,s.customer_id)=(c.company_id,c.id)
            LEFT JOIN customer_memberships m ON (m.company_id,m.customer_id)=(c.company_id,c.id)
            """;
    private static final String ACTIVE_WHERE="""
            WHERE c.company_id=? AND c.status='ACTIVE' AND (s.customer_id IS NOT NULL OR m.customer_id IS NOT NULL)
            """;
    private static final String ACCOUNT_QUERY="""
        SELECT c.id AS "customerId",c.name AS "customerName",c.phone,m.mall_member_id AS "externalMemberId",
          (s.customer_id IS NOT NULL) AS "hasLedger",s.expires_on::text AS "expiresOn",
          v.orders AS "orderCount",v.activities AS "activityCount", v.total::text AS total,v.used::text AS used,
          (v.total-v.used)::text AS balance,v.total::text AS quota,v.used::text AS returned,
          CASE WHEN v.total IS NOT NULL THEN greatest(0.00,v.total-v.used)::text END AS remaining,
          CASE WHEN v.total IS NOT NULL THEN greatest(0.00,v.used-v.total)::text END AS exceeded,
          coalesce(v.total>0 AND v.used>=v.total,false) AS "fullyReturned",
          CASE WHEN v.total>0 THEN least(100,round(100*v.used/v.total,1)) ELSE 0 END AS "progressPercent"
        """+FROM_CUSTOMERS+"LEFT JOIN LATERAL ("+ACCOUNT_TOTALS+") v ON s.customer_id IS NOT NULL "+ACTIVE_WHERE;
    public Map<String,Object> accounts(Actor a,String search,int cursor,int limit){
        String where="";
        var args=new ArrayList<Object>();args.add(a.company());
        if(!search.isEmpty()){
            String like="%"+search.replace("\\","\\\\").replace("%","\\%").replace("_","\\_")+"%";
            where+=" AND (c.name ILIKE ? OR c.id ILIKE ? OR m.mall_member_id ILIKE ? OR c.phone ILIKE ?)";
            args.addAll(List.of(like,like,like,like));
        }
        long total=db.count("SELECT count(*) "+FROM_CUSTOMERS+ACTIVE_WHERE+where,args.toArray());
        args.add(limit);args.add(cursor);
        var rows=db.rows(ACCOUNT_QUERY+where+" ORDER BY c.name,c.id LIMIT ? OFFSET ?",args.toArray());
        var result=new LinkedHashMap<String,Object>();result.put("items",rows);result.put("total",total);
        result.put("nextCursor",(long)cursor+rows.size()<total?String.valueOf((long)cursor+rows.size()):null);return result;
    }
    public Map<String,Object> account(Actor a,String customer){
        return db.one(ACCOUNT_QUERY+" AND c.id=?",a.company(),customer);
    }
    public List<Map<String,Object>> activities(Actor a,String customer,String id,int cursor,int limit){
        return db.rows("""
            SELECT e.id,coalesce(e.detail->>'title',e.detail->>'content','历史累计已用') AS title,
              e.amount::text,e.business_at AS "businessAt",e.actor_name AS "actorName",e.detail->>'reason' AS note,
              EXISTS(SELECT 1 FROM member_value_entries r WHERE r.reversal_of=e.id) AS reversed
            FROM member_value_entries e WHERE company_id=? AND customer_id=? AND (?::text IS NULL OR id=?)
              AND (kind='DEBIT' OR (kind='OPENING_USED' AND amount>0))
            ORDER BY business_at DESC,created_at DESC,id LIMIT ? OFFSET ?
            """,a.company(),customer,id,id,limit,cursor);
    }
    public BigDecimal balance(Actor a,String customer){return new BigDecimal(Db.str(summary(a,customer),"balance"));}
    public Optional<BigDecimal> reconciliationSnapshot(Actor a,String customer,String source){
        return db.rows("""
            SELECT reported_used FROM (SELECT id,reported_used FROM member_value_sources
                WHERE company_id=? AND customer_id=? ORDER BY ingest_sequence DESC LIMIT 1) latest
            WHERE id=? AND reported_used IS NOT NULL AND NOT EXISTS
                (SELECT 1 FROM member_value_entries WHERE source_id=latest.id AND kind='OPENING_USED')
            """,a.company(),customer,source).stream().map(row->(BigDecimal)row.get("reported_used")).findFirst();
    }
    public boolean recordEvidence(Actor a,String customer,String entry,String source,String evidence,String reason){
        return db.update("""
            INSERT INTO member_value_reconciliations(company_id,customer_id,entry_id,source_id,evidence_ref,reason)
            VALUES (?,?,?,?,?,?) ON CONFLICT(company_id,evidence_ref) DO NOTHING
            """,a.company(),customer,entry,source,evidence,reason)==1;
    }
    public record Entry(String kind, BigDecimal amount, BigDecimal before, BigDecimal after, OffsetDateTime occurred,
                        Object detail,String key,String source,String order,String hash,String original){}
    public String append(Actor a,String customer,Entry e){
        return append(a,customer,e,null);
    }
    public String append(Actor a,String customer,Entry e,String batch){
        String id=Db.id();
        db.update("""
            INSERT INTO member_value_entries(id,company_id,customer_id,kind,amount,balance_before,balance_after,actor_id,
                actor_name,business_at,detail,request_key,source_id,order_no,order_hash,reversal_of,commerce_import_id)
            SELECT ?,?,?,?,?,?,?,id,name,?,?::jsonb,?,?,?,?,?,? FROM users WHERE company_id=? AND id=?
            """,id,a.company(),customer,e.kind(),e.amount(),e.before(),e.after(),e.occurred(),db.write(e.detail()),e.key(),
            e.source(),e.order(),e.hash(),e.original(),batch,a.company(),a.id());
        if("DEBIT".equals(e.kind()) || "REVERSAL".equals(e.kind()))
            db.notify(a,a.id(),"MEMBER_VALUE_"+e.kind(),id,"member-value:"+id);
        return id;
    }
    public Map<String,Object> debit(Actor a,String customer,String id){
        return db.one("""
            SELECT d.amount, EXISTS(SELECT 1 FROM member_value_entries r WHERE r.reversal_of=d.id) AS reversed
            FROM member_value_entries d WHERE company_id=? AND customer_id=? AND id=? AND kind='DEBIT'
            """,a.company(),customer,id);
    }
    public void allocate(Actor a,String customer,String entry,BigDecimal remaining){
        if(remaining.signum()==0)return;
        var orders=db.rows("""
            SELECT e.id,e.amount-coalesce(sum(p.amount),0) AS available FROM member_value_entries e
            LEFT JOIN member_value_allocations p ON p.credit_id=e.id WHERE e.company_id=? AND e.customer_id=? AND e.kind='CREDIT'
            GROUP BY e.id HAVING e.amount>coalesce(sum(p.amount),0) ORDER BY e.business_at,e.created_at,e.id
            """,a.company(),customer);
        for(var order:orders){
            var part=remaining.min((BigDecimal)order.get("available"));
            db.update("INSERT INTO member_value_allocations VALUES (?,?,?,?,?)",a.company(),customer,entry,order.get("id"),part);
            remaining=remaining.subtract(part);if(remaining.signum()==0)return;
        }
        throw new IllegalStateException("Member ledger allocation imbalance");
    }
    public void reverseAllocation(Actor a,String customer,String reversal,String debit){
        db.update("""
            INSERT INTO member_value_allocations SELECT company_id,customer_id,?,credit_id,-amount
            FROM member_value_allocations WHERE company_id=? AND customer_id=? AND entry_id=?
            """,reversal,a.company(),customer,debit);
    }
    public List<Map<String,Object>> entries(Actor a,String customer,int cursor,int limit){
        return db.rows("""
            SELECT id,kind,amount::text,"balance_before"::text AS "balanceBefore",balance_after::text AS "balanceAfter",
                actor_name AS "actorName",business_at AS "businessAt",created_at AS "createdAt",detail,
                reversal_of AS "reversalOf" FROM member_value_entries
            WHERE company_id=? AND customer_id=? ORDER BY created_at DESC,id LIMIT ? OFFSET ?
            """,a.company(),customer,limit,cursor);
    }
    public List<Map<String,Object>> audit(Actor a,String customer,String actor,String kind,LocalDate from,LocalDate to,int cursor,int limit){
        var sql=new StringBuilder("""
            SELECT e.id,e.customer_id AS "customerId",c.name AS "customerName",e.kind,e.amount::text,
              e.balance_before::text AS "balanceBefore",e.balance_after::text AS "balanceAfter",e.actor_id AS "actorId",
              e.actor_name AS "actorName",e.business_at AS "businessAt",e.created_at AS "createdAt",
              e.detail->>'content' AS content,e.detail->>'quantity' AS quantity,coalesce(x.reason,e.detail->>'reason') AS reason,
              x.evidence_ref AS "evidenceRef",x.source_id AS "reconciliationSource",
              e.order_no AS "orderNo",e.reversal_of AS "reversalOf",
              EXISTS(SELECT 1 FROM member_value_entries r WHERE r.reversal_of=e.id) AS reversed
            FROM member_value_entries e JOIN customers c ON (c.company_id,c.id)=(e.company_id,e.customer_id)
            LEFT JOIN member_value_reconciliations x ON (x.company_id,x.customer_id,x.entry_id)=(e.company_id,e.customer_id,e.id)
            WHERE e.company_id=?
            """);
        var args=new ArrayList<Object>();args.add(a.company());
        if(customer!=null&&!customer.isBlank()){sql.append(" AND e.customer_id=?");args.add(customer);}
        if(actor!=null&&!actor.isBlank()){sql.append(" AND e.actor_id=?");args.add(actor);}
        if(kind!=null&&!kind.isBlank()){sql.append(" AND e.kind=?");args.add(kind);}
        var zone=ZoneId.of("Asia/Shanghai");
        if(from!=null){sql.append(" AND e.business_at>=?");args.add(from.atStartOfDay(zone).toOffsetDateTime());}
        if(to!=null){sql.append(" AND e.business_at<?");args.add(to.plusDays(1).atStartOfDay(zone).toOffsetDateTime());}
        sql.append(" ORDER BY e.created_at DESC,e.id LIMIT ? OFFSET ?");args.add(limit);args.add(cursor);
        return db.rows(sql.toString(),args.toArray());
    }
}
