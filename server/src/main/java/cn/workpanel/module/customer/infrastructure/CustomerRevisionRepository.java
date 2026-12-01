package cn.workpanel.module.customer.infrastructure;

import cn.workpanel.core.*;
import cn.workpanel.module.customer.domain.CustomerProfileFields;
import org.springframework.stereotype.Repository;
import java.util.*;

@Repository
public class CustomerRevisionRepository {
    private final Db db;
    public CustomerRevisionRepository(Db db){this.db=db;}

    public Map<String,Object> entry(Actor actor,String customer,String id){
        return db.one("SELECT id,title,content,version FROM customer_entries WHERE company_id=? AND customer_id=? AND id=?",actor.company(),customer,id);
    }
    public void applyProfile(Actor actor,String id,int version,Map<String,Object> changes){
        var cols=new StringJoiner(",");var args=new ArrayList<Object>();
        changes.forEach((key,value)->{
            String column=switch(key){
                case "name","contacts","phone","email","note" -> key;
                default -> Objects.requireNonNull(CustomerProfileFields.COLUMNS.get(key));
            };
            String param=switch(key){case "contacts","tags"->"?::jsonb";case "birthDate"->"?::date";default->"?";};
            if(Set.of("phone","email","creditCode").contains(key)&&value!=null&&!value.toString().isEmpty()&&
                db.count("SELECT count(*) FROM customers WHERE company_id=? AND id<>? AND status='ACTIVE' AND lower("+column+")=lower(?)",actor.company(),id,value)>0)
                throw new ApiError(409,"CUSTOMER_DUPLICATE","联系方式或信用代码已被使用");
            cols.add(column+"="+param);args.add(param.equals("?::jsonb")?db.write(value):value);
        });
        args.add(actor.company());args.add(id);args.add(version);
        Db.conflict(db.update("UPDATE customers SET "+cols+",version=version+1,updated_at=now() WHERE company_id=? AND id=? AND version=?",args.toArray()));
        if(changes.containsKey("contacts"))db.update("""
            DELETE FROM customer_entry_grants g WHERE company_id=? AND customer_id=? AND resource LIKE 'contact:%'
            AND NOT EXISTS(SELECT 1 FROM customers c,jsonb_array_elements(c.contacts) item WHERE c.id=g.customer_id AND c.company_id=g.company_id AND g.resource='contact:'||(item->>'id'))
            """,actor.company(),id);
    }
    public void grantNewEntry(Actor approver,String customer,String applicant,String entry){
        db.update("INSERT INTO customer_entry_grants(company_id,customer_id,recipient_id,resource,granted_by) VALUES(?,?,?,?,?)",approver.company(),customer,applicant,"entry:"+entry,approver.id());
    }
    public boolean pending(Actor a,String customer){
        return db.count("SELECT count(*) FROM review_requests WHERE company_id=? AND applicant_id=? AND target_id=? AND kind IN ('CUSTOMER_UPDATE','CUSTOMER_ENTRY_UPDATE') AND status='PENDING'",a.company(),a.id(),customer)>0;
    }
    public List<String> history(Actor a,String customer,boolean founder){
        if(founder)db.one("SELECT id FROM customers WHERE company_id=? AND id=?",a.company(),customer);
        return db.rows("SELECT id FROM review_requests WHERE company_id=? AND target_id=? AND kind IN ('CUSTOMER_UPDATE','CUSTOMER_ENTRY_UPDATE') AND (? OR applicant_id=?) ORDER BY created_at DESC,id",
            a.company(),customer,founder,a.id()).stream().map(r->Db.str(r,"id")).toList();
    }
}
