package cn.workpanel.integration;
import cn.workpanel.support.IntegrationTestSupport;

import cn.workpanel.core.Db;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import static org.junit.jupiter.api.Assertions.*;

/** 一次真实 HTTP 链路：注册关闭→在职账号登录→候选组织修改→审核生效。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "app.admin-account=integration-admin", "app.admin-password=Initial-test-password-2026", "app.admin-phone=13900000001"
})
class MemberBEndToEndTest extends IntegrationTestSupport {
    @Autowired BCryptPasswordEncoder encoder;
    static final String PASSWORD = "End-to-end-password-2026";
    java.util.List<String> previousReviewers;
    @BeforeEach @Override public void fixture() {
        company = "default"; department = "product"; otherDepartment = "engineering";
        // 注册固定进入默认公司，临时隔离其他测试的审核人，结束后恢复其职责。
        previousReviewers = db.rows("SELECT id FROM users WHERE company_id=? AND company_reviewer=true", company).stream().map(row -> Db.str(row,"id")).toList();
        db.update("UPDATE users SET company_reviewer=false WHERE company_id=? AND company_reviewer=true", company);
        admin = user(company, department, "", "ADMIN", false);
        db.update("UPDATE users SET password_hash=?,must_change_password=true,department_id=NULL WHERE id=?", encoder.encode("Initial-test-password-2026"), admin);
        reviewer = user(company, department, "", "ADMIN", true);
        db.update("UPDATE users SET password_hash=? WHERE id=?", encoder.encode(PASSWORD), reviewer);
        db.update("INSERT INTO reporting_relations(employee_id,manager_id,company_id) VALUES (?,?,?)",admin,reviewer,company);
    }
    @AfterEach void restoreReviewers() {
        db.update("UPDATE users SET company_reviewer=false WHERE id IN (?,?)", admin, reviewer);
        if (previousReviewers != null) for (String id : previousReviewers) db.update("UPDATE users SET company_reviewer=true WHERE id=?", id);
    }
    @Test void closedRegistrationAndApprovedOrganizationChangeWithRealSessions() throws Exception {
        String adminAccount = Db.str(db.one("SELECT account FROM users WHERE id=?", admin), "account");
        var adminLogin = call(200, "POST", "/auth/login", admin, Map.of("account", adminAccount, "password", "Initial-test-password-2026"));
        tokens.put(admin, adminLogin.get("token").asText());
        call(403, "GET", "/organization", admin, null);
        call(200, "POST", "/auth/password", admin, Map.of("oldPassword", "Initial-test-password-2026", "newPassword", PASSWORD));
        tokens.put(admin, call(200, "POST", "/auth/login", admin, Map.of("account", adminAccount, "password", PASSWORD)).get("token").asText());
        var reviewerAccount = db.one("SELECT account FROM users WHERE id=?", reviewer).get("account");
        tokens.put(reviewer, call(200, "POST", "/auth/login", reviewer, Map.of("account", reviewerAccount, "password", PASSWORD)).get("token").asText());
        String account="e2e-"+Db.id();
        call(404,"POST","/auth/register",admin,Map.of("account",account,"password",PASSWORD,"departmentId",department));
        assertEquals(0,db.count("SELECT count(*) FROM users WHERE account=?",account));
        employee=user(company,department,"","EMPLOYEE",false);
        db.update("UPDATE users SET account=?,password_hash=? WHERE id=?",account,encoder.encode(PASSWORD),employee);
        tokens.put(employee,call(200,"POST","/auth/login",null,Map.of("account",account,"password",PASSWORD)).get("token").asText());
        call(200, "GET", "/organization", employee, null);
        // 人员变更申请由管理员提出，因此审核人应是管理员的直属上级，而不是被修改员工的直属上级。
        String revision = revision(employee, Map.of("departmentId", otherDepartment)).get("id").asText();
        assertEquals(department, call(200, "GET", "/auth/me", employee, null).get("department_id").asText());
        int revisionVersion = ((Number) db.one("SELECT expected_version FROM review_requests WHERE id=?", revision).get("expected_version")).intValue();
        call(403, "POST", "/reviews/" + revision + "/decision", admin,
                Map.of("approve", true, "expectedVersion", revisionVersion));
        call(200, "POST", "/reviews/" + revision + "/decision", reviewer,
                Map.of("approve", true, "reason", "直属复核", "expectedVersion", revisionVersion));
        assertEquals(otherDepartment, call(200, "GET", "/auth/me", employee, null).get("department_id").asText());
        assertEquals(2, db.count("SELECT version FROM users WHERE id=?", employee));
        // 调岗只生效一次并保留审计。
        assertEquals(1, db.count("SELECT count(*) FROM audit_records WHERE type='REVISION_APPLIED' AND object_id=?", employee));
        call(200, "POST", "/auth/logout", employee, null);
        call(401, "GET", "/auth/me", employee, null);
    }
}
