package cn.workpanel.module.customer.infrastructure;

import cn.workpanel.core.*;
import cn.workpanel.module.customer.domain.CustomerDraft;
import java.util.*;
import org.springframework.stereotype.Repository;

@Repository
public class CustomerTransferRepository {
    private final Db db;

    public CustomerTransferRepository(Db db) {
        this.db = db;
    }

    public List<Map<String, Object>> exportSources(Actor actor, List<String> ids) {
        if (ids.isEmpty()) return List.of();
        var sources = db.rows("""
            SELECT 'CUSTOMER' AS type, id, version FROM customers
            WHERE company_id=? AND id IN (SELECT jsonb_array_elements_text(?::jsonb))
            """, actor.company(), db.write(ids));
        if (sources.size() != ids.size()) throw ApiError.conflict();
        return sources;
    }

    public boolean duplicate(Actor a, CustomerDraft d) {
        return db.count(
            "SELECT count(*) FROM customers WHERE company_id=? AND ((kind=? AND lower(name)=lower(?)) OR (?<>'' AND phone=?) OR (?<>'' AND lower(email)=lower(?)) OR (status='ACTIVE' AND credit_code=?) OR external_id=?)",
            a.company(), d.kind(), d.name(), d.phone(), d.phone(), d.email(), d.email(), d.profile().get("creditCode"), d.externalId()
        ) > 0;
    }

    public Map<String, Object> savePreview(Actor a, String filename, List<Map<String, Object>> rows, String attachmentId) {
        db.update("DELETE FROM customer_import_batches WHERE company_id=? AND result IS NULL AND created_at<now()-interval '7 days'", a.company());
        String id = Db.id();
        db.update(
            "INSERT INTO customer_import_batches(id,company_id,actor_id,filename,rows,attachment_id) VALUES (?,?,?,?,?::jsonb,?)",
            id, a.company(), a.id(), filename, db.write(rows), attachmentId
        );
        if (attachmentId != null) {
            db.update("UPDATE attachments SET expires_at=now()+interval '2 hours' WHERE company_id=? AND id=?", a.company(), attachmentId);
        }
        return batch(a, id, false);
    }

    public Map<String, Object> batch(Actor a, String id, boolean lock) {
        return db.one(
            "SELECT *,expires_at<=now() AS expired FROM customer_import_batches WHERE company_id=? AND actor_id=? AND id=?" + (lock ? " FOR UPDATE" : ""),
            a.company(), a.id(), id
        );
    }

    public void complete(Actor a, String id, Map<String, Object> result, String attachmentId) {
        db.update(
            "UPDATE customer_import_batches SET result=?::jsonb,rows='[]'::jsonb WHERE company_id=? AND actor_id=? AND id=?",
            db.write(result), a.company(), a.id(), id
        );
        if (attachmentId != null && !attachmentId.isBlank()) {
            db.update("UPDATE attachments SET expires_at=NULL WHERE company_id=? AND id=?", a.company(), attachmentId);
        }
    }

    public Map<String, Object> archiveAttachment(String company, String batchId) {
        return db.one("""
            SELECT f.* FROM customer_import_batches b
            JOIN attachments f ON f.company_id=b.company_id AND f.id=b.attachment_id
            WHERE b.company_id=? AND b.id=? AND f.storage_state='READY' AND (f.expires_at IS NULL OR f.expires_at>now())
            """, company, batchId);
    }
}
