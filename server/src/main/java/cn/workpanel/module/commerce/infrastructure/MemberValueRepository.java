package cn.workpanel.module.commerce.infrastructure;

import cn.workpanel.core.*;
import java.util.*;
import org.springframework.stereotype.Repository;

@Repository
public class MemberValueRepository {
    private final Db db;
    public MemberValueRepository(Db db){this.db=db;}
    public List<Map<String,Object>> confirmedPeriods(Actor actor,String customer,boolean history){
        return confirmedPeriods(actor,customer,history,null);
    }
    public List<Map<String,Object>> confirmedPeriods(Actor actor,String customer,boolean history,
                                                     java.time.OffsetDateTime before){
        return db.rows("""
            SELECT id,member_no AS "memberNo",starts_on AS "startsOn",ends_on AS "endsOn",coalesce(allowance,paid)::text AS total,
              redeemed::text AS used,remaining::text AS balance,used_at AS "banquetUsedAt"
            FROM customer_member_periods WHERE company_id=? AND customer_id=?
            AND (? OR (now() AT TIME ZONE 'Asia/Shanghai')::date BETWEEN starts_on AND ends_on)
            AND (?::timestamptz IS NULL OR created_at < ?)
            ORDER BY starts_on DESC
            """,actor.company(),customer,history,before,before);
    }
}
