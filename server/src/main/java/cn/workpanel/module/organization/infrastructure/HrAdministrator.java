package cn.workpanel.module.organization.infrastructure;

import cn.workpanel.core.Db;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Repository;

/** The configured account, not an ADMIN role or a historical grant, owns HR records. */
@Repository
public class HrAdministrator implements cn.workpanel.shared.application.DesignatedAdministrator {
    private static final String ELIGIBLE = """
        role='ADMIN' AND status='ACTIVE' AND NOT must_change_password AND account=? AND account<>''
        """;
    private final Db db;
    private final String account;

    public HrAdministrator(Db db, @Value("${app.admin-account:}") String account) {
        this.db = db;
        this.account = account == null || account.isBlank() ? "" : account;
    }

    public Optional<String> inCompany(String company) {
        return db.rows("SELECT id FROM users WHERE company_id=? AND " + ELIGIBLE, company, account)
            .stream().map(row -> Db.str(row, "id")).findFirst();
    }

    public boolean allows(String company, String user) {
        return inCompany(company).filter(user::equals).isPresent();
    }

    /** Correlated with notification alias n so reads and marking use one database snapshot. */
    public String notificationPredicate() {
        return "(n.type<>'CONTRACT_EXPIRY' OR EXISTS (SELECT 1 FROM users u WHERE u.id=n.recipient_id"
            + " AND u.company_id=n.company_id AND " + ELIGIBLE + "))";
    }

    public String configuredAccount() { return account; }
}
