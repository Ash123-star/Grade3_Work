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

    public Set<String> grants(Actor a,String customer) {
        var result=new HashSet<String>();
        for(var row:db.rows("SELECT resource FROM customer_entry_grants WHERE company_id=? AND customer_id=? AND recipient_id=?",a.company(),customer,a.id()))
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
    public List<Map<String,Object>> grantsForFounder(Actor a,String customer) {
        return db.rows("SELECT g.recipient_id AS \"recipientId\",u.name AS \"recipientName\",u.status AS \"recipientStatus\",g.resource,g.granted_by AS \"grantedBy\",g.created_at AS \"createdAt\" FROM customer_entry_grants g JOIN users u ON u.company_id=g.company_id AND u.id=g.recipient_id WHERE g.company_id=? AND g.customer_id=? ORDER BY u.name,g.recipient_id,g.resource",a.company(),customer);
    }
    public List<String> visibleCustomers(Actor a) {
        return db.rows("SELECT DISTINCT customer_id FROM customer_entry_grants WHERE company_id=? AND recipient_id=? ORDER BY customer_id",a.company(),a.id())
            .stream().map(r->Db.str(r,"customer_id")).toList();
    }
}
