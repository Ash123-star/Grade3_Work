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
    @org.springframework.beans.factory.annotation.Value("${app.web-admin-account}") private String webAccount;
    private final Db db;

    public HrAdministrator(Db db) {
        this.db = db;
    }

    public List<String> inCompany(String company) {
        return db.rows("SELECT id FROM users WHERE company_id=? AND account=? AND " + ELIGIBLE + " ORDER BY id", company,webAccount)
            .stream().map(row -> Db.str(row, "id")).toList();
    }

    public boolean allows(String company, String user) {
        return db.count("SELECT count(*) FROM users WHERE company_id=? AND id=? AND account=? AND " + ELIGIBLE, company,user,webAccount) == 1;
    }

    /** Correlated with notification alias n so reads and marking use one database snapshot. */
    public String notificationPredicate(boolean web) {
        if(!web)return "n.type NOT IN ('CONTRACT_EXPIRY','BANQUET_USED') AND (n.type<>'FOLLOWUP_DUE' OR EXISTS (SELECT 1 FROM customer_personal_plans p WHERE p.company_id=n.company_id AND p.actor_id=n.recipient_id AND p.id=n.object_id AND p.next_follow_up_at<=now()))";
        return "n.type<>'FOLLOWUP_DUE' AND EXISTS (SELECT 1 FROM users u WHERE u.id=n.recipient_id"
            + " AND u.company_id=n.company_id AND " + ELIGIBLE + " AND u.account='" + webAccount.replace("'","''") + "')"
            + " AND (n.type<>'CONTRACT_EXPIRY' OR EXISTS (SELECT 1 FROM employee_contracts c WHERE c.company_id=n.company_id AND c.id=n.object_id AND c.status='SIGNED' AND n.body->>'version'=c.version::text))";
    }
}
