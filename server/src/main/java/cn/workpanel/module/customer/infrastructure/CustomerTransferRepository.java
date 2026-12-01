package cn.workpanel.module.customer.infrastructure;
import cn.workpanel.core.*;
import cn.workpanel.module.memory.application.*;
import cn.workpanel.module.memory.infrastructure.*;

import cn.workpanel.*;
import cn.workpanel.module.customer.domain.CustomerDraft;
import org.springframework.stereotype.Repository;
import java.util.*;

@Repository
public class CustomerTransferRepository {
    private final Db db;
    public CustomerTransferRepository(Db db){this.db=db;}
    public boolean duplicate(Actor a,CustomerDraft d) {
        return db.count("SELECT count(*) FROM customers WHERE company_id=? AND ((kind=? AND lower(name)=lower(?)) OR (?<>'' AND phone=?) OR (?<>'' AND lower(email)=lower(?)) OR (status='ACTIVE' AND credit_code=?) OR external_id=?)",
            a.company(),d.kind(),d.name(),d.phone(),d.phone(),d.email(),d.email(),d.profile().get("creditCode"),d.externalId())>0;
    }
    public Map<String,Object> savePreview(Actor a,String filename,List<Map<String,Object>> rows) {
        db.update("DELETE FROM customer_import_batches WHERE company_id=? AND result IS NULL AND created_at<now()-interval '7 days'",a.company());
        String id=Db.id();
        db.update("INSERT INTO customer_import_batches(id,company_id,actor_id,filename,rows) VALUES (?,?,?,?,?::jsonb)",id,a.company(),a.id(),filename,db.write(rows));
        return batch(a,id,false);
    }
    public Map<String,Object> batch(Actor a,String id,boolean lock) {
        return db.one("SELECT *,expires_at<=now() AS expired FROM customer_import_batches WHERE company_id=? AND actor_id=? AND id=?"+(lock?" FOR UPDATE":""),a.company(),a.id(),id);
    }
    public void complete(Actor a,String id,Map<String,Object> result) {
        db.update("UPDATE customer_import_batches SET result=?::jsonb,rows='[]'::jsonb WHERE company_id=? AND actor_id=? AND id=?",db.write(result),a.company(),a.id(),id);
    }
}
