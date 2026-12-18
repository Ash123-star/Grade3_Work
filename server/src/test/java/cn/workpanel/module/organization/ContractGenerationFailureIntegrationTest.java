package cn.workpanel.module.organization;

import cn.workpanel.core.Db;
import cn.workpanel.module.attachment.StorageTestConfiguration;
import cn.workpanel.module.organization.application.ContractDocumentGenerator;
import cn.workpanel.support.IntegrationTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.when;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "app.admin-account=integration-admin", "app.admin-password=Initial-test-password-2026",
    "app.web-admin-account=contract-lifecycle","app.admin-phone=13900000001", "app.jobs-enabled=false"
})
@Import(StorageTestConfiguration.class)
class ContractGenerationFailureIntegrationTest extends IntegrationTestSupport {
    @org.springframework.test.context.DynamicPropertySource
    static void isolate(org.springframework.test.context.DynamicPropertyRegistry p){cn.workpanel.support.QueueTestSchema.register(p);}
    @org.junit.jupiter.api.BeforeEach void designate(){
        db.update("UPDATE users SET account='contract-lifecycle' WHERE id=?",admin);
        db.update("UPDATE sessions SET web_admin=true WHERE user_id=?",admin);
    }
    @org.junit.jupiter.api.AfterEach void resetAccount(){db.update("UPDATE users SET account=? WHERE id=?","org-"+admin,admin);}


    @MockBean ContractDocumentGenerator generator;

    @Test void failedGenerationKeepsDraftAndCanRetrySameVersion() throws Exception {
        String path = "/hr/employees/" + employee + "/contract-draft";
        int version = call(200, "GET", path, admin, null).path("version").asInt();
        var fields = new LinkedHashMap<String,Object>();
        fields.put("term", "期限"); fields.put("work", "工作"); fields.put("hours", "工时");
        fields.put("pay", "报酬"); fields.put("benefits", "福利"); fields.put("protection", "保护");
        fields.put("termination", "解除");
        var body = new LinkedHashMap<String,Object>();
        body.put("version", version); body.put("title", "劳动合同");
        body.put("startsOn", LocalDate.now(ZoneId.of("Asia/Shanghai")).toString());
        body.put("endsOn", LocalDate.now(ZoneId.of("Asia/Shanghai")).plusDays(30).toString());
        body.put("fields", fields);
        int updated = call(200, "PUT", path, admin, body).path("version").asInt();

        when(generator.generate(any(), nullable(byte[].class)))
            .thenThrow(new IllegalStateException("renderer unavailable"))
            .thenReturn(new ContractDocumentGenerator.GeneratedDocuments(
                "docx".getBytes(StandardCharsets.UTF_8), "pdf".getBytes(StandardCharsets.UTF_8)));
        call(502, "POST", path + "/submit", admin, Map.of("version", updated));
        var failed = db.one("SELECT status,generation_attempts,last_generation_error FROM employee_contract_drafts WHERE employee_id=?", employee);
        assertEquals("DRAFT", failed.get("status"));
        assertEquals(1, ((Number) failed.get("generation_attempts")).intValue());
        assertTrue(String.valueOf(failed.get("last_generation_error")).contains("GENERATION_FAILED"));

        var submitted = call(200, "POST", path + "/submit", admin, Map.of("version", updated));
        assertEquals("PENDING_SIGNATURE", submitted.path("status").asText());
        assertEquals(1, ((Number) db.one("SELECT generation_attempts FROM employee_contract_drafts WHERE employee_id=?", employee)
            .get("generation_attempts")).intValue());
    }
}
