package cn.workpanel.module.organization.infrastructure;

import cn.workpanel.core.Db;
import java.util.List;
import org.springframework.stereotype.Repository;

/** Bootstrap credentials and historical grants do not determine runtime permissions. */
@Repository
public class HrAdministrator implements cn.workpanel.shared.application.DesignatedAdministrator {
    private static final String ELIGIBLE = """
        role='ADMIN' AND status='ACTIVE' AND NOT must_change_password
        """;
    private final Db db;

    public HrAdministrator(Db db) {
        this.db = db;
    }

    public List<String> inCompany(String company) {
        return db.rows("SELECT id FROM users WHERE company_id=? AND " + ELIGIBLE + " ORDER BY id", company)
            .stream().map(row -> Db.str(row, "id")).toList();
    }

    public boolean allows(String company, String user) {
        return db.count("SELECT count(*) FROM users WHERE company_id=? AND id=? AND " + ELIGIBLE, company, user) == 1;
    }

    /** Correlated with notification alias n so reads and marking use one database snapshot. */
    public String notificationPredicate() {
        return "(n.type<>'CONTRACT_EXPIRY' OR EXISTS (SELECT 1 FROM users u WHERE u.id=n.recipient_id"
            + " AND u.company_id=n.company_id AND " + ELIGIBLE + "))";
    }
}
