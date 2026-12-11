package cn.workpanel.module.organization;

import cn.workpanel.core.Db;
import cn.workpanel.module.attachment.StorageTestConfiguration;
import cn.workpanel.module.organization.application.ContractReminders;
import cn.workpanel.support.IntegrationTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "app.admin-account=integration-admin", "app.admin-password=Initial-test-password-2026",
    "app.admin-phone=13900000001", "app.jobs-enabled=false"
})
@Import(StorageTestConfiguration.class)
class ContractLifecycleIntegrationTest extends IntegrationTestSupport {
    private static final String HR_ACCOUNT = "hr-lifecycle-" + Db.id();

    @org.springframework.boot.test.context.TestConfiguration
    static class HrFixtureConfig {
        @Bean @Primary
        cn.workpanel.module.organization.infrastructure.HrAdministrator fixtureHr(Db db) {
            return new cn.workpanel.module.organization.infrastructure.HrAdministrator(db, HR_ACCOUNT);
        }
    }

    @BeforeEach void selectAdmin() { db.update("UPDATE users SET account=? WHERE id=?", HR_ACCOUNT, admin); }
    @AfterEach void releaseAdmin() { db.update("UPDATE users SET account=? WHERE id=?", "org-" + admin, admin); }
    @Autowired ContractReminders reminders;

    private String path() { return "/hr/employees/" + employee + "/contract-draft"; }
    private String today() { return LocalDate.now(ZoneId.of("Asia/Shanghai")).toString(); }

    private Map<String,Object> content(int version) {
        var fields = new LinkedHashMap<String,Object>();
        fields.put("term", "固定期限，试用期三个月");
        fields.put("work", "运营与客户服务");
        fields.put("hours", "标准工时");
        fields.put("pay", "月度劳动报酬");
        fields.put("benefits", "依法缴纳社会保险");
        fields.put("protection", "提供劳动保护");
        fields.put("termination", "按法律规定解除");
        var body = new LinkedHashMap<String,Object>();
        body.put("version", version);
        body.put("title", "劳动合同");
        body.put("startsOn", today());
        body.put("endsOn", LocalDate.now(ZoneId.of("Asia/Shanghai")).plusDays(30).toString());
        body.put("fields", fields);
        return body;
    }

    @Test void draftLocksGeneratesSignsArchivesAndTerminates() throws Exception {
        var initial = call(200, "GET", path(), admin, null);
        assertEquals("DRAFT", initial.path("status").asText());
        for (String denied : new String[]{employee, reviewer, founder, foreign})
            call(403, "GET", path(), denied, null);
        var updated = call(200, "PUT", path(), admin, content(initial.path("version").asInt()));
        assertEquals(2, updated.path("version").asInt());
        call(409, "POST", path() + "/submit", admin, Map.of("version", 1));

        var submitted = call(200, "POST", path() + "/submit", admin, Map.of("version", 2));
        assertEquals("PENDING_SIGNATURE", submitted.path("status").asText());
        assertEquals(2, submitted.path("generated_version").asInt());
        assertEquals(3, submitted.path("version").asInt());
        assertFalse(submitted.path("docx_attachment_id").asText().isBlank());
        assertFalse(submitted.path("pdf_attachment_id").asText().isBlank());
        assertEquals("READY", db.one("SELECT storage_state FROM attachments WHERE id=?",
            submitted.path("pdf_attachment_id").asText()).get("storage_state"));
        var replayed = call(200, "POST", path() + "/submit", admin, Map.of("version", 2));
        assertEquals("PENDING_SIGNATURE", replayed.path("status").asText());
        assertEquals(3, replayed.path("version").asInt());
        call(409, "PUT", path(), admin, Map.of("version", 3, "fields", Map.of("work", "试图修改")));

        var signed = call(200, "POST", path() + "/sign", admin,
            Map.of("version", 3, "signedOn", today()));
        assertEquals("SIGNED", signed.path("status").asText());
        assertEquals(4, signed.path("version").asInt());
        String contract = signed.path("contract_id").asText();
        assertFalse(contract.isBlank());
        assertEquals("SIGNED", db.one("SELECT status FROM employee_contracts WHERE id=?", contract).get("status"));
        assertEquals(submitted.path("pdf_attachment_id").asText(),
            db.one("SELECT attachment_id FROM employee_contracts WHERE id=?", contract).get("attachment_id"));
        assertEquals(1, reminders.scan(LocalDate.now(ZoneId.of("Asia/Shanghai")), company));

        var terminated = call(200, "POST", path() + "/terminate", admin,
            Map.of("version", 4, "reason", "协商解除", "effectiveOn", today()));
        assertEquals("TERMINATED", terminated.path("status").asText());
        assertEquals(5, terminated.path("version").asInt());
        assertEquals("TERMINATED", db.one("SELECT status FROM employee_contracts WHERE id=?", contract).get("status"));
        assertEquals(0, reminders.scan(LocalDate.now(ZoneId.of("Asia/Shanghai")), company));
        var list = call(200, "GET", "/hr/contracts", admin, null);
        assertEquals(1, list.path("total").asInt());
        assertEquals("TERMINATED", list.path("items").get(0).path("status").asText());
    }

    @Test void incompleteDraftAndWrongStateAreRejectedWithoutGeneration() throws Exception {
        var initial = call(200, "GET", path(), admin, null);
        var body = new LinkedHashMap<String,Object>();
        body.put("version", initial.path("version").asInt());
        body.put("title", "劳动合同");
        body.put("startsOn", today());
        body.put("endsOn", LocalDate.now(ZoneId.of("Asia/Shanghai")).plusDays(30).toString());
        var updated = call(200, "PUT", path(), admin, body);
        call(400, "POST", path() + "/submit", admin, Map.of("version", updated.path("version").asInt()));
        assertEquals("DRAFT", db.one("SELECT status FROM employee_contract_drafts WHERE employee_id=?", employee).get("status"));
        assertEquals(0, ((Number) db.one("SELECT generation_attempts FROM employee_contract_drafts WHERE employee_id=?", employee)
            .get("generation_attempts")).intValue());
        call(409, "POST", path() + "/sign", admin, Map.of("version", updated.path("version").asInt(), "signedOn", today()));
    }
}
