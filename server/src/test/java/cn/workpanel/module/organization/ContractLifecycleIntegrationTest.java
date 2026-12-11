package cn.workpanel.module.organization;

import cn.workpanel.core.Db;
import cn.workpanel.support.IntegrationTestSupport;
import cn.workpanel.module.organization.application.ContractGenerationService;
import cn.workpanel.module.attachment.StorageTestConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.junit.jupiter.api.*;
import java.time.*;
import java.util.*;
import java.net.*;
import java.net.http.*;
import java.nio.file.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "app.admin-account=integration-admin","app.admin-password=Initial-test-password-2026","app.admin-phone=13900000001","app.jobs-enabled=false"})
@Import(StorageTestConfiguration.class)
class ContractLifecycleIntegrationTest extends IntegrationTestSupport {
    static final String ACCOUNT="contract-lifecycle-fixture";
    @org.springframework.boot.test.context.TestConfiguration static class Config {
        @Bean @Primary cn.workpanel.module.organization.infrastructure.HrAdministrator admin(Db db){return new cn.workpanel.module.organization.infrastructure.HrAdministrator(db,ACCOUNT);}
    }
    @Autowired ContractGenerationService generation;
    @Autowired StorageTestConfiguration.MemoryStorage storage;
    @BeforeEach void selectAdmin(){db.update("UPDATE users SET account=? WHERE id=?",ACCOUNT,admin);}
    @AfterEach void release(){storage.failPut.set(false);db.update("UPDATE users SET account=? WHERE id=?","old-"+admin,admin);}
    String path(){return "/hr/employees/"+employee+"/contract-draft";}
    @Test void openApiDescribesNewEndpoints()throws Exception {
        var api=call(200,"GET","/openapi",admin,null);var paths=api.path("paths");
        assertTrue(paths.path("/api/hr/employees/{employee}/contract-draft/status").has("post"));
        assertTrue(paths.path("/api/hr/employees/{employee}/contract-draft/generation").has("post"));
        assertTrue(paths.path("/api/admin/employees/{applicant}/review-fallback").has("put"));
        assertTrue(paths.path("/api/customers/{id}/change-requests").path("post").path("description").asText().contains("PARTICIPATION_UPDATE"));
        Path output=Path.of("../output/phase2-fixes/openapi.json");Files.createDirectories(output.getParent());Files.writeString(output,api.toPrettyString());
    }
    @Test void completeTermsSignatureProofAndImmutableHistoryAreRequired()throws Exception {
        var ready=new HashMap<String,Object>(Map.of("version",1,"status","READY_TO_SIGN","termType","FIXED",
            "startsOn","2026-01-01","endsOn","2027-01-01","reason","合成验收"));
        call(400,"POST",path()+"/status",admin,ready);
        var terms=new HashMap<String,String>();
        for(String field:List.of("employer","employee","term","work","hours","pay","benefits","protection","termination"))terms.put(field,"合成测试条款 "+field);
        call(200,"PUT",path(),admin,Map.of("version",1,"fields",terms));
        ready.put("version",2);var prepared=call(200,"POST",path()+"/status",admin,ready);
        assertEquals("READY_TO_SIGN",prepared.path("status").asText());
        String file=Db.id();db.update("INSERT INTO attachments(id,company_id,owner_id,filename,content_type,data,file_hash) VALUES (?,?,?,'signed.pdf','application/pdf',?,'test')",file,company,admin,new byte[]{1,2,3});
        var sign=new HashMap<String,Object>(Map.of("version",3,"status","SIGNED","signedOn",LocalDate.now(ZoneId.of("Asia/Shanghai")).toString(),"attachmentId",file,"confirmSigned",false,"reason","确认合成签署附件"));
        call(400,"POST",path()+"/status",admin,sign);assertEquals(0,db.count("SELECT count(*) FROM employee_contracts WHERE company_id=?",company));
        sign.put("confirmSigned",true);call(403,"POST",path()+"/status",employee,sign);
        var signed=call(200,"POST",path()+"/status",admin,sign);String archive=signed.path("archive_id").asText();assertFalse(archive.isBlank());
        call(409,"POST",path()+"/status",admin,sign);
        call(409,"PUT",path(),admin,Map.of("version",4,"fields",Map.of("pay","覆盖已签工资")));
        call(200,"POST",path()+"/status",admin,Map.of("version",4,"status","ENDED","reason","合成终止"));
        assertEquals("ENDED",db.one("SELECT lifecycle_state FROM employee_contracts WHERE id=?",archive).get("lifecycle_state"));
        assertEquals(2,db.count("SELECT count(*) FROM employee_contract_versions WHERE contract_id=?",archive));
        call(409,"POST",path()+"/status",admin,Map.of("version",5,"status","DRAFT","reason","不应覆盖"));
        call(200,"POST",path()+"/status",admin,Map.of("version",5,"status","DRAFT","newAgreement",true,"reason","明确新建修订"));
        assertEquals("SIGNED",db.one("SELECT status FROM employee_contract_draft_versions WHERE employee_id=? AND version=4",employee).get("status"));
        assertEquals(1,db.count("SELECT count(*) FROM employee_contracts WHERE id=?",archive));
    }
    @Test void generationFailureRetriesSameSnapshotAndBothFormatsRemainPrivate()throws Exception {
        String root=path()+"/generation";
        call(200,"POST",root,admin,Map.of("version",1));call(200,"POST",root,admin,Map.of("version",1));
        assertEquals(1,db.count("SELECT count(*) FROM employee_contract_generations WHERE employee_id=?",employee));
        storage.failPut.set(true);generation.runPending();
        assertEquals("FAILED",call(200,"GET",root+"?version=1",admin,null).path("state").asText());
        storage.failPut.set(false);call(200,"POST",root,admin,Map.of("version",1));generation.runPending();
        var result=call(200,"GET",root+"?version=1",admin,null);assertEquals("READY",result.path("state").asText());
        byte[] docx=download(root+"/1/docx"),pdf=download(root+"/1/pdf");
        try(var document=new org.apache.poi.xwpf.usermodel.XWPFDocument(new java.io.ByteArrayInputStream(docx));
            var pdfDocument=org.apache.pdfbox.Loader.loadPDF(pdf)) {
            String word=document.getParagraphs().stream().map(p->p.getText()).reduce("",(a,b)->a+"\n"+b);
            String text=new org.apache.pdfbox.text.PDFTextStripper().getText(pdfDocument);
            for(String expected:List.of("组织测试","草稿","版本：1","【待填写】")){assertTrue(word.contains(expected));assertTrue(text.contains(expected),expected);}
            Path output=Path.of("../output/contract-rendering");Files.createDirectories(output);Files.write(output.resolve("draft.docx"),docx);Files.write(output.resolve("draft.pdf"),pdf);
            javax.imageio.ImageIO.write(new org.apache.pdfbox.rendering.PDFRenderer(pdfDocument).renderImageWithDPI(0,100),"PNG",output.resolve("draft-page-1.png").toFile());
        }
        call(403,"GET",root+"?version=1",employee,null);
        call(403,"GET","/attachments/"+result.path("pdfId").asText(),employee,null);
        String oldAccount=ACCOUNT;db.update("UPDATE users SET account=? WHERE id=?","revoked-"+admin,admin);
        call(403,"GET",root+"?version=1",admin,null);db.update("UPDATE users SET account=? WHERE id=?",oldAccount,admin);
        call(200,"PUT",path(),admin,Map.of("version",1,"fields",Map.of("work","第二版工作")));
        assertArrayEquals(pdf,download(root+"/1/pdf"));
        assertEquals("NOT_REQUESTED",call(200,"GET",root+"?version=2",admin,null).path("state").asText());
    }
    byte[] download(String path)throws Exception {
        var response=http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api"+path)).header("Authorization","Bearer "+tokens.get(admin)).GET().build(),HttpResponse.BodyHandlers.ofByteArray());
        assertEquals(200,response.statusCode(),new String(response.body(),java.nio.charset.StandardCharsets.UTF_8));return response.body();
    }
}
