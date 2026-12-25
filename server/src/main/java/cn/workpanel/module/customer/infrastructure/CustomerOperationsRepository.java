package cn.workpanel.module.customer.infrastructure;

import cn.workpanel.core.*;
import java.util.*;
import org.springframework.stereotype.Repository;

@Repository
public class CustomerOperationsRepository {
    private final Db db;
    public CustomerOperationsRepository(Db db) { this.db=db; }

    public Map<String,Object> overview(Actor a){
        var counts=db.one("""
            SELECT count(*) AS "ALL",count(*) FILTER(WHERE kind='INDIVIDUAL') AS "INDIVIDUAL",
              count(*) FILTER(WHERE kind='ENTERPRISE') AS "ENTERPRISE",
              count(*) FILTER(WHERE member) AS "MEMBER",count(*) FILTER(WHERE NOT member) AS "NON_MEMBER",
              count(*) FILTER(WHERE status='ARCHIVED') AS "ARCHIVED",
              count(*) FILTER(WHERE created_at>=date_trunc('month',now(),'Asia/Shanghai')) AS "NEW"
            FROM (SELECT c.*,EXISTS(SELECT 1 FROM customer_member_periods m
                  WHERE (m.company_id,m.customer_id)=(c.company_id,c.id)) AS member FROM customers c WHERE c.company_id=?) s
            """,a.company());
        var team=db.rows("""
            WITH progress AS (SELECT actor_id,count(*) AS amount FROM customer_progress
                  WHERE company_id=? AND created_at>=now()-interval '30 days' GROUP BY actor_id),
            plans AS (SELECT actor_id,count(*) AS late FROM customer_personal_plans
                  WHERE company_id=? AND next_follow_up_at<now() GROUP BY actor_id)
            SELECT u.name,u.job_title AS title,coalesce(p.amount,0) AS "followUpCount",coalesce(l.late,0) AS late
            FROM users u LEFT JOIN progress p ON p.actor_id=u.id LEFT JOIN plans l ON l.actor_id=u.id
            WHERE u.company_id=? AND u.status='ACTIVE' ORDER BY 3 DESC,u.name,u.id
            """,a.company(),a.company(),a.company());
        var wallet=db.one("""
            SELECT (now() AT TIME ZONE 'Asia/Shanghai')::date::text AS today,
                CASE WHEN count(coalesce(allowance,paid))=count(*) THEN sum(coalesce(allowance,paid))::text END AS total,
                CASE WHEN count(redeemed)=count(*) THEN sum(redeemed)::text END AS used,
                CASE WHEN count(remaining)=count(*) THEN sum(remaining)::text END AS balance,
                count(*) FILTER (WHERE coalesce(allowance,paid) IS NULL OR redeemed IS NULL OR remaining IS NULL) AS "unverifiedPeriods"
            FROM customer_member_periods WHERE company_id=?
            """,a.company());
        return Map.of("counts",counts,"team",team,"wallet",wallet);
    }

    public Map<String,Object> periods(Actor a,String customer,int offset,int limit){
        String where=" FROM customer_member_periods WHERE company_id=? AND customer_id=?";
        var total=db.count("SELECT count(*)"+where,a.company(),customer);
        if(total==0)throw ApiError.notFound();
        var rows=db.rows("""
            SELECT id AS "periodId",member_no AS "memberNo",starts_on AS "startsOn",ends_on AS "endsOn",
              used_at AS "banquetUsedAt",used_progress IS NOT NULL AS "banquetUsed",
              coalesce(allowance,paid)::text AS total,redeemed::text AS used,remaining::text AS balance,
              CASE WHEN (now() AT TIME ZONE 'Asia/Shanghai')::date < starts_on THEN 'UPCOMING'
                   WHEN (now() AT TIME ZONE 'Asia/Shanghai')::date > ends_on THEN 'EXPIRED'
                   ELSE 'CURRENT' END AS status
            """+where+" ORDER BY starts_on DESC LIMIT ? OFFSET ?",a.company(),customer,limit,offset);
        return Map.of("items",rows,"total",total);
    }

    public Map<String,Object> members(Actor a,String search,int offset,int limit){
        String from="""
             FROM customers c JOIN LATERAL (
                SELECT * FROM customer_member_periods p WHERE (p.company_id,p.customer_id)=(c.company_id,c.id)
                ORDER BY (starts_on<=(now() AT TIME ZONE 'Asia/Shanghai')::date) DESC,
                         CASE WHEN starts_on>(now() AT TIME ZONE 'Asia/Shanghai')::date THEN starts_on END ASC,
                         starts_on DESC LIMIT 1) m ON true
             WHERE c.company_id=? AND (strpos(lower(c.name),lower(?))>0 OR strpos(m.member_no,?)>0)
            """;
        var rows=db.rows("""
            SELECT c.id,c.name,m.member_no AS "memberNo",m.id AS "periodId",m.starts_on AS "startsOn",m.ends_on AS "endsOn",
              m.used_at AS "banquetUsedAt",coalesce(m.allowance,m.paid)::text AS total,m.redeemed::text AS used,m.remaining::text AS balance
            """+from+" ORDER BY c.name,c.id LIMIT ? OFFSET ?",a.company(),search,search,limit,offset);
        return Map.of("items",rows,"total",db.count("SELECT count(*)"+from,a.company(),search,search));
    }

    public Map<String,Object> redemptions(Actor a,String customer,int offset,int limit){
        db.one("SELECT id FROM customers WHERE company_id=? AND id=?",a.company(),customer);
        String history="""
            WITH history AS (
                SELECT r.id,r.period_id,p.member_no,r.redeemed_on,r.amount,r.order_no
                FROM customer_member_redemptions r
                JOIN customer_member_periods p ON (p.company_id,p.id)=(r.company_id,r.period_id)
                WHERE r.company_id=? AND r.customer_id=?
                UNION ALL
                SELECT 'mall:'||o.order_no,o.period_id,p.member_no,
                    (b.created_at AT TIME ZONE 'Asia/Shanghai')::date,o.deducted,o.order_no
                FROM customer_member_periods p
                JOIN member_import_orders o ON (o.company_id,o.period_id)=(p.company_id,p.id)
                JOIN member_import_batches b ON (b.company_id,b.id)=(o.company_id,o.batch_id)
                WHERE p.company_id=? AND p.customer_id=? AND o.deducted>0
                  AND NOT EXISTS (
                      SELECT 1 FROM customer_member_redemptions r
                      WHERE (r.company_id,r.customer_id,r.order_no)=(p.company_id,p.customer_id,o.order_no)
                  )
            )
            """;
        var items=db.rows(history+"""
            SELECT id,period_id AS "periodId",member_no AS "memberNo",
              to_char(redeemed_on,'YYYY-MM-DD') AS "redeemedOn",amount::text AS amount,order_no AS "orderNo"
            FROM history ORDER BY redeemed_on DESC,id DESC LIMIT ? OFFSET ?
            """,a.company(),customer,a.company(),customer,limit,offset);
        var total=db.count(history+"SELECT count(*) FROM history",a.company(),customer,a.company(),customer);
        return Map.of("items",items,"total",total);
    }
}
