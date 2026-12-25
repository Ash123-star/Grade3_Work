package cn.workpanel.module.organization;

import cn.workpanel.core.Db;
import cn.workpanel.module.attachment.StorageTestConfiguration;
import cn.workpanel.module.organization.application.ContractReminders;
import cn.workpanel.support.IntegrationTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "app.admin-account=integration-admin", "app.admin-password=Initial-test-password-2026",
    "app.web-admin-account=contract-lifecycle","app.admin-phone=13900000001", "app.jobs-enabled=false"
})
@Import(StorageTestConfiguration.class)
class ContractLifecycleIntegrationTest extends IntegrationTestSupport {
    @org.springframework.test.context.DynamicPropertySource
    static void isolate(org.springframework.test.context.DynamicPropertyRegistry p){cn.workpanel.support.QueueTestSchema.register(p);}
    @org.junit.jupiter.api.BeforeEach void designate(){
        db.update("UPDATE users SET account='contract-lifecycle' WHERE id=?",admin);
        db.update("UPDATE sessions SET web_admin=true WHERE user_id=?",admin);
    }
    @org.junit.jupiter.api.AfterEach void resetAccount(){db.update("UPDATE users SET account=? WHERE id=?","org-"+admin,admin);}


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

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans={false,true})
    void draftLocksGeneratesSignsArchivesAndTerminates(boolean scan) throws Exception {
        var initial = call(200, "GET", path(), admin, null);
        assertEquals("DRAFT", initial.path("status").asText());
        for (String denied : new String[]{employee, leader, founder, foreign})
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

        call(400,"POST",path()+"/sign",admin,Map.of("version",3,"signedOn",today()));
        String attachment=Db.id();
        db.update("""
            INSERT INTO attachments(id,company_id,owner_id,filename,content_type,data,file_hash,contract_intake,signed_for)
            VALUES (?,?,?,'signed.pdf','application/pdf',?,?,true,?)
            """,attachment,company,admin,new byte[]{1,2,3},Db.hash(new byte[]{1,2,3}),employee);
        String pdfId=attachment;
        if(scan){
            db.update("UPDATE attachments SET signed_for=NULL WHERE id=?",pdfId);
            attachment=Db.id();
            db.update("""
                INSERT INTO attachments(id,company_id,owner_id,filename,content_type,data,file_hash,contract_intake)
                VALUES (?,?,?,'scan.png','image/png',?,?,true)
                """,attachment,company,admin,new byte[]{4,5,6},Db.hash(new byte[]{4,5,6}));
            db.update("INSERT INTO signed_original_previews(company_id,employee_id,original_id,pdf_id) VALUES (?,?,?,?)",company,employee,attachment,pdfId);
        }
        var signed = call(200, "POST", path() + "/sign", admin,
            Map.of("version", 3, "signedOn", today(),"signedConfirmed",true,"attachmentId",attachment));
        assertEquals("SIGNED", signed.path("status").asText());
        assertEquals(4, signed.path("version").asInt());
        String contract = signed.path("contract_id").asText();
        assertFalse(contract.isBlank());
        assertEquals("SIGNED", db.one("SELECT status FROM employee_contracts WHERE id=?", contract).get("status"));
        assertEquals(attachment,
            db.one("SELECT attachment_id FROM employee_contracts WHERE id=?", contract).get("attachment_id"));
        assertEquals(1, reminders.scan(LocalDate.now(ZoneId.of("Asia/Shanghai")), company));

        var terminated = call(200, "POST", path() + "/terminate", admin,
            Map.of("version", 4, "reason", "协商解除", "effectiveOn", today()));
        assertEquals("TERMINATED", terminated.path("status").asText());
        assertEquals(5, terminated.path("version").asInt());
        assertEquals("DISABLED", db.one("SELECT status FROM users WHERE id=?", employee).get("status"));
        assertEquals(0, db.count("SELECT count(*) FROM sessions WHERE user_id=?", employee));
        call(401, "GET", "/auth/me", employee, null);
        assertEquals(2,db.count("SELECT count(*) FROM employee_contract_versions WHERE contract_id=? AND original_id=? AND pdf_id=?",contract,attachment,pdfId));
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
        call(409, "POST", path() + "/sign", admin, Map.of("version", updated.path("version").asInt(), "signedOn", today(),"attachmentId","missing","signedConfirmed",true));
    }
}
