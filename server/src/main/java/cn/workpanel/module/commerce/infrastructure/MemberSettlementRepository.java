package cn.workpanel.module.commerce.infrastructure;

import cn.workpanel.core.*;
import cn.workpanel.module.commerce.domain.MemberSettlement.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import org.springframework.stereotype.Repository;

@Repository
public class MemberSettlementRepository {
    private final Db db;
    public MemberSettlementRepository(Db db){this.db=db;}
    public void lockCompany(Actor a){
        db.one("SELECT pg_advisory_xact_lock(hashtextextended(?,0))","customer-profile:"+a.company());
    }
    public Map<String,List<Customer>> customers(String company,List<String> names,boolean lock){
        if(names.isEmpty())return Map.of();
        var args=new ArrayList<Object>();args.add(company);args.addAll(names);
        String filter=" WHERE c.company_id=? AND c.status='ACTIVE' AND c.created_by IS NOT NULL AND c.name IN ("+Db.placeholders(names.size())+")";
        if(lock)db.rows("SELECT c.id FROM customers c"+filter+" ORDER BY c.id FOR UPDATE",args.toArray());
        var result=new HashMap<String,List<Customer>>();
        for(var row:db.rows("""
            SELECT c.name,c.id,p.id AS period,p.member_no,p.starts_on::text,p.ends_on::text,
                CASE WHEN p.allowance IS NOT NULL OR p.paid=p.remaining+p.redeemed THEN p.remaining END AS balance
            FROM customers c LEFT JOIN LATERAL (
                SELECT * FROM customer_member_periods m WHERE (m.company_id,m.customer_id)=(c.company_id,c.id)
                ORDER BY starts_on DESC LIMIT 1) p ON true
            """+filter+" ORDER BY c.id",args.toArray())){
            var period=(String)row.get("period");
            result.computeIfAbsent(Db.str(row,"name"),k->new ArrayList<>()).add(new Customer(Db.str(row,"id"),
                Db.str(row,"member_no"),period,period==null?null:LocalDate.parse(Db.str(row,"starts_on")),
                period==null?null:LocalDate.parse(Db.str(row,"ends_on")),(BigDecimal)row.get("balance")));
        }
        return result;
    }
    public Map<String,Prior> prior(String company,List<String> ids){
        if(ids.isEmpty())return Map.of();
        var args=new ArrayList<Object>();args.add(company);args.addAll(ids);
        var result=new HashMap<String,Prior>();
        for(var r:db.rows("""
            SELECT o.order_no,o.amount,o.won,p.customer_id,p.ends_on::text FROM member_import_orders o
            JOIN customer_member_periods p ON (p.company_id,p.id)=(o.company_id,o.period_id)
            WHERE o.company_id=? AND o.order_no IN (
            """+Db.placeholders(ids.size())+")",args.toArray()))
            result.put(Db.str(r,"order_no"),new Prior(Db.str(r,"customer_id"),LocalDate.parse(Db.str(r,"ends_on")),
                (BigDecimal)r.get("amount"),(Boolean)r.get("won")));
        return result;
    }
    public Map<String,Object> apply(Actor actor,Plan plan,String hash,int rows,LocalDate today,String archiveAttachmentId){
        String batch=Db.id(),company=actor.company();
        var periods=new HashMap<String,String>();
        var total=plan.postings().stream().map(p->new BigDecimal(p.line().deducted())).reduce(BigDecimal.ZERO,BigDecimal::add);
        var receipt=new LinkedHashMap<String,Object>();
        receipt.put("batchId",batch);
        receipt.put("imported",plan.postings().size());
        receipt.put("deducted",total.toPlainString());
        receipt.put("opened",plan.lines().stream().filter(l->l.action()==Action.OPEN).count());
        receipt.put("renewed",plan.lines().stream().filter(l->l.action()==Action.RENEW).count());
        receipt.put("skipped",plan.lines().size()-plan.postings().size());
        if(archiveAttachmentId!=null) receipt.put("archiveAttachmentId",archiveAttachmentId);
        db.update("INSERT INTO member_import_batches(company_id,id,actor_id,file_hash,source_rows,receipt,attachment_id) VALUES (?,?,?,?,?,?::jsonb,?)",
            company,batch,actor.id(),hash,rows,db.write(receipt),archiveAttachmentId);
        for(var p:plan.postings()){
            var c=p.customer();var line=p.line();
            if(line.action()==Action.OPEN||line.action()==Action.RENEW){
                String period=Db.id();periods.put(c.id(),period);
                db.update("""
                    INSERT INTO customer_member_periods(id,company_id,customer_id,member_no,starts_on,ends_on,source_ref,allowance,paid,redeemed,remaining)
                    VALUES (?,?,?,?,?,?,?,10000,0,0,10000)
                    """,period,company,c.id(),c.memberNo().isBlank()?"M"+Db.id().replace("-",""):c.memberNo(),today,p.expiry(),"mall:"+batch+":"+c.id());
            }
            String period=periods.getOrDefault(c.id(),c.period());
            var before=new BigDecimal(line.before());var debit=new BigDecimal(line.deducted());var after=new BigDecimal(line.after());
            Db.conflict(db.update("""
                UPDATE customer_member_periods SET remaining=?,redeemed=redeemed+?
                WHERE company_id=? AND customer_id=? AND id=? AND ends_on=? AND remaining=?
                """,after,debit,company,c.id(),period,p.expiry(),before));
            db.update("""
                INSERT INTO member_import_orders(company_id,order_no,batch_id,period_id,source_rows,amount,won,balance_before,deducted,balance_after)
                VALUES (?,?,?,?,?::jsonb,?,?,?,?,?)
                """,company,line.orderId(),batch,period,db.write(line.rows()),p.amount(),p.won(),before,debit,after);
        }
        db.audit(actor,"MEMBER_ORDERS_CONFIRMED",batch,null,receipt,"商城会员订单导入");
        return receipt;
    }

    public Map<String,Object> archiveAttachment(String company,String batchId){
        return db.one("""
            SELECT f.* FROM member_import_batches b
            JOIN attachments f ON f.company_id=b.company_id AND f.id=b.attachment_id
            WHERE b.company_id=? AND b.id=? AND f.storage_state='READY'
            """,company,batchId);
    }
}
