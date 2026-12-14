package cn.workpanel.module.customer.infrastructure;

import cn.workpanel.core.*;
import cn.workpanel.module.customer.domain.CustomerOperations.*;
import java.util.*;
import org.springframework.stereotype.Repository;

@Repository
public class CustomerOperationsRepository {
    private final Db db;
    public CustomerOperationsRepository(Db db) { this.db=db; }

    // Use the latest published progress even if it clears a previous appointment.
    private static final String BASE="""
        WITH clock AS (SELECT (now() AT TIME ZONE 'Asia/Shanghai')::date AS today),
        facts AS (
          SELECT c.company_id,c.id,c.name,c.kind,c.tier,c.version,today,
            CASE WHEN c.status='ARCHIVED' THEN 'ARCHIVED' ELSE c.lifecycle_stage END AS phase,
            (c.created_at AT TIME ZONE 'Asia/Shanghai')::date AS created,
            (c.last_follow_up_at AT TIME ZONE 'Asia/Shanghai')::date AS last_date,
            (p.next_follow_up_at AT TIME ZONE 'Asia/Shanghai')::date AS due,
            p.id AS progress, p.follow_up_type AS method,
            CASE WHEN c.kind='INDIVIDUAL' THEN c.birth_date END AS birth,
            extract(year FROM today)::int-extract(year FROM c.birth_date)::int AS years,
            EXISTS (SELECT 1 FROM member_value_accounts m WHERE (m.company_id,m.customer_id)=(c.company_id,c.id)) AS ledger
          FROM customers c CROSS JOIN clock
          LEFT JOIN LATERAL (
            SELECT id,next_follow_up_at,follow_up_type FROM customer_progress
            WHERE company_id=c.company_id AND customer_id=c.id ORDER BY created_at DESC,id DESC LIMIT 1
          ) p ON true WHERE c.company_id=?
        ), base AS (
          SELECT *,today-coalesce(last_date,created) AS idle,phase<>'ARCHIVED' AS live,
            CASE WHEN (birth+make_interval(years=>years))::date<today
              THEN (birth+make_interval(years=>years+1))::date
              ELSE (birth+make_interval(years=>years))::date END AS birthday FROM facts
        )
        """;
    private static String predicate(Filter f) {
        return switch(f) {
            case ALL -> "true";
            case NEW -> "created BETWEEN date_trunc('month',today)::date AND today";
            case VIP,NORMAL -> "tier='"+f+"'";
            case INDIVIDUAL,ENTERPRISE -> "kind='"+f+"'";
            case LEDGER -> "ledger";
            case LEAD,PROSPECT,ACTIVE_CUSTOMER,AT_RISK,ARCHIVED -> "phase='"+f+"'";
            case DUE -> "live AND due BETWEEN today AND today+6";
            case LATE -> "live AND due<today";
            case FOLLOW -> "live AND due<=today+6";
            case SILENT15,QUIET -> "live AND idle>15";
            case SILENT30 -> "live AND idle>30";
            case BIRTHS,BIRTHDAY -> "live AND birthday BETWEEN today AND today+6";
            case OWNER -> """
                live AND EXISTS (SELECT 1 FROM customer_owners o
                    WHERE (o.company_id,o.customer_id)=(b.company_id,b.id) AND o.user_id=?)
                """;
        };
    }
    private static String occurrence(Filter f) {
        return switch(f) {
            case FOLLOW -> "progress";
            case QUIET -> "coalesce(progress,'created:'||created::text)";
            case BIRTHDAY -> "birthday::text";
            default -> "NULL::text";
        };
    }
    public Map<String,Object> overview(Actor a) {
        var counts=new StringJoiner(",");
        for(Filter f:Filter.values()) if(!f.reminder()&&f!=Filter.OWNER)
            counts.add("count(*) FILTER (WHERE "+predicate(f)+") AS \""+f+"\"");
        var totals=db.one(BASE+"SELECT "+counts+" FROM base",a.company());
        var wallet=db.one("""
            SELECT total::text,used::text,(total-used)::text AS balance,
              (now() AT TIME ZONE 'Asia/Shanghai')::date::text AS today FROM (
                SELECT coalesce(sum(amount) FILTER (WHERE kind='CREDIT'),0.00) AS total,
                    coalesce(sum(CASE WHEN kind IN ('OPENING_USED','DEBIT') THEN amount
                      WHEN kind='REVERSAL' THEN -amount ELSE 0.00 END),0.00) AS used
                FROM member_value_entries WHERE company_id=?
            ) v
            """,a.company());
        var team=db.rows(BASE+"""
            SELECT u.id,u.name,u.status,u.job_title AS title,count(*) AS total,
                count(*) FILTER (WHERE last_date BETWEEN today-29 AND today) AS covered,
                count(*) FILTER (WHERE due BETWEEN today AND today+6) AS due,
                count(*) FILTER (WHERE due<today) AS late
            FROM base b JOIN customer_owners o ON (o.company_id,o.customer_id)=(b.company_id,b.id)
            JOIN users u ON (u.company_id,u.id)=(o.company_id,o.user_id)
            WHERE live GROUP BY u.id,u.name,u.status ORDER BY total DESC,u.id
            """,a.company());
        var trend=db.rows(BASE+"""
            , arrivals AS (
              SELECT today-created AS days,count(*) AS added,
                count(*) FILTER (WHERE tier='VIP') AS vip
              FROM base WHERE created BETWEEN today-13 AND today GROUP BY today-created
            ), appointments AS (
              SELECT due-today AS days,count(*) AS amount
              FROM base WHERE live AND due BETWEEN today AND today+6 GROUP BY due-today
            )
            SELECT coalesce(added,0) AS added,coalesce(vip,0) AS vip,coalesce(amount,0) AS due
            FROM generate_series(0,13) i LEFT JOIN arrivals ON arrivals.days=13-i
              LEFT JOIN appointments ON appointments.days=i ORDER BY i
            """,a.company());
        return Map.of("counts",totals,"wallet",wallet,"team",team,"trend",trend);
    }

    public Map<String,Object> list(Actor a,Filter f,String owner,String search,boolean handled,int offset,int limit,String id) {
        var args=new ArrayList<Object>();
        args.add(a.company());
        if(f==Filter.OWNER)args.add(owner);
        String sql=BASE+", selected AS (SELECT b.*,"+occurrence(f)+" AS event FROM base b WHERE "+predicate(f);
        if(id!=null){sql+=" AND b.id=?";args.add(id);}
        if(!search.isBlank()){
            sql+=" AND strpos(lower(b.name),lower(?))>0";
            args.add(search);
        }
        sql+="""
            ), matches AS (
              SELECT s.*,coalesce(r.version,0) AS revision FROM selected s
              LEFT JOIN customer_reminder_state r ON (r.company_id,r.customer_id)=(s.company_id,s.id)
                AND r.category=? AND r.occurrence=s.event
              WHERE coalesce(r.handled,false)=?
            )
            """;
        args.add(f.name());args.add(handled);
        String order=switch(f){
            case FOLLOW,DUE,LATE -> "due";
            case BIRTHDAY,BIRTHS -> "birthday";
            case QUIET,SILENT15,SILENT30 -> "idle DESC";
            default -> "created DESC";
        };
        args.add(limit);args.add(offset);
        return db.one(sql+"""
            SELECT (SELECT count(*) FROM matches) AS total,
              coalesce(jsonb_agg(to_jsonb(page)),'[]'::jsonb) AS items FROM (
                SELECT id,name,tier,kind,version,phase,created,last_date AS "lastDate",due,method,
                  birthday,idle,revision,event AS occurrence,due-today AS "dueDays",birthday-today AS "birthDays",
                  (SELECT string_agg(u.name,'、' ORDER BY o.position) FROM customer_owners o
                   JOIN users u ON (u.company_id,u.id)=(o.company_id,o.user_id)
                   WHERE (o.company_id,o.customer_id)=(m.company_id,m.id)) AS owners
                FROM matches m ORDER BY
            """+order+",id LIMIT ? OFFSET ?) page",args.toArray());
    }

    public void setReminder(Actor a,Reminder r) {
        db.update("""
            INSERT INTO customer_reminder_state(company_id,customer_id,category,occurrence,handled,actor_id,version)
            VALUES (?,?,?,?,?,?,1)
            ON CONFLICT (company_id,customer_id,category) DO UPDATE SET occurrence=excluded.occurrence,
                handled=excluded.handled,actor_id=excluded.actor_id,updated_at=now(),
                version=CASE WHEN customer_reminder_state.occurrence=excluded.occurrence
                    THEN customer_reminder_state.version+1 ELSE 1 END
            """,a.company(),r.id(),r.category().name(),r.occurrence(),r.handled(),a.id());
    }

    public Map<String,Object> handoffOptions(Actor a) {
        var people=db.rows("""
            SELECT id,name,job_title AS title FROM users
            WHERE company_id=? AND status='ACTIVE' AND NOT must_change_password ORDER BY name,id
            """,a.company());
        var history=db.rows("""
            SELECT f.name AS source,t.name AS recipient,r.reason,
                jsonb_array_length(r.after_value->'customers') AS amount,
                to_char(r.created_at AT TIME ZONE 'Asia/Shanghai','YYYY-MM-DD HH24:MI') AS time
            FROM audit_records r
            JOIN users f ON f.company_id=r.company_id AND f.id=r.after_value->>'source'
            JOIN users t ON t.company_id=r.company_id AND t.id=r.after_value->>'recipient'
            WHERE r.company_id=? AND r.type='CUSTOMER_HANDOFF' ORDER BY r.id DESC LIMIT 20
            """,a.company());
        return Map.of("people",people,"history",history);
    }

    public void requireRecipient(Actor a,String recipient) {
        if(db.rows("SELECT id FROM users WHERE company_id=? AND id=? AND status='ACTIVE' AND NOT must_change_password FOR SHARE",
                a.company(),recipient).isEmpty())throw ApiError.bad("INVALID_RECIPIENT","接收人不可用，请刷新");
    }

    public void replace(Actor a,Selection c,String source,String recipient) {
        // If the recipient already co-owns this customer, keep the earlier slot.
        var slots=db.rows("""
            SELECT user_id FROM customer_owners WHERE company_id=? AND customer_id=?
              AND user_id IN (?,?) ORDER BY position FOR UPDATE
            """,a.company(),c.id(),source,recipient);
        if(slots.stream().noneMatch(row->source.equals(row.get("user_id"))))throw ApiError.conflict();
        if(slots.size()==2) Db.conflict(db.update("DELETE FROM customer_owners WHERE company_id=? AND customer_id=? AND user_id=?",
            a.company(),c.id(),slots.getLast().get("user_id")));
        if(source.equals(slots.getFirst().get("user_id")))
            Db.conflict(db.update("""
                UPDATE customer_owners SET user_id=?,assigned_by=?,created_at=now()
                WHERE company_id=? AND customer_id=? AND user_id=?
                """,recipient,a.id(),a.company(),c.id(),source));
        Db.conflict(db.update("""
            UPDATE customers SET version=version+1,updated_at=now(),
                owner_id=(SELECT user_id FROM customer_owners WHERE company_id=? AND customer_id=? ORDER BY position LIMIT 1)
            WHERE company_id=? AND id=? AND version=? AND status='ACTIVE' AND lifecycle_stage<>'ARCHIVED'
            """,a.company(),c.id(),a.company(),c.id(),c.version()));
    }
}
