package cn.workpanel.module.organization;

import cn.workpanel.core.Db;
import cn.workpanel.module.attachment.StorageTestConfiguration;
import cn.workpanel.support.IntegrationTestSupport;
import cn.workpanel.support.QueueTestSchema;
import com.fasterxml.jackson.databind.JsonNode;
import com.sun.net.httpserver.HttpServer;
import java.awt.image.BufferedImage;
import java.io.*;
import java.net.*;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicIntegerArray;
import java.util.zip.*;
import javax.imageio.ImageIO;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.encryption.*;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "app.admin-account=integration-admin","app.admin-password=Initial-test-password-2026",
    "app.web-admin-account=intake-admin","app.admin-phone=13900000001","app.jobs-enabled=false","app.ai-ocr-enabled=true","app.deepseek-key=fixture"})
@Import(StorageTestConfiguration.class)
class ContractIntakeIntegrationTest extends IntegrationTestSupport {
    private static final String ROOT="/admin/console/contracts/intake";
    private static final String[] NAMES={"合同甲","合同乙","合同丙","合同丁"};
    private static final Queue<String> sources=new ConcurrentLinkedQueue<>();
    private static final AtomicInteger active=new AtomicInteger(),peak=new AtomicInteger();
    private static final AtomicIntegerArray attempts=new AtomicIntegerArray(18);
    private static final AtomicInteger PHONE_SEQUENCE=new AtomicInteger((int)(System.nanoTime()>>>1));
    private static final AtomicInteger ID_SEQUENCE=new AtomicInteger((int)((System.nanoTime()>>>1)&~1));
    private static volatile String matchedPhone="";
    private static HttpServer stub;
    private static String text(String name){
        return "劳动合同 甲方：示例公司 乙方："+name+" 合同期限一年 签署日期：2026-01-01 月薪：8500元 工作岗位：工程师 部门：本部门 本团队 工作职责：研发";
    }
    @DynamicPropertySource static void endpoints(DynamicPropertyRegistry props)throws IOException{
        QueueTestSchema.register(props);
        stub=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        stub.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        stub.createContext("/extract",x->{
            peak.accumulateAndGet(active.incrementAndGet(),Math::max);
            try(x){
                if(!"contract".equals(x.getRequestHeaders().getFirst("X-Document-Mode"))){x.sendResponseHeaders(400,-1);return;}
                int w=ImageIO.read(x.getRequestBody()).getWidth();
                if(w>=14&&w<=17){
                    int count=attempts.incrementAndGet(w);
                    try{Thread.sleep(150);}catch(InterruptedException e){Thread.currentThread().interrupt();return;}
                    if(w==15&&count==1){x.sendResponseHeaders(429,-1);return;}
                    if(w==16){x.sendResponseHeaders(422,-1);return;}
                    if(w==17&&count==1)return;
                }
                if(w==14){x.sendResponseHeaders(503,-1);return;}
                String s=switch(w){case 11->text(NAMES[0]);case 12->text(NAMES[1]);case 13->"小票";
                    case 18->text(NAMES[2])+" 手机号："+matchedPhone;
                    case 19->"劳动合同 甲方：示例公司 乙方："+NAMES[2]+" 合同期限一年 月薪：8500元 工作岗位：工程师 部门：本部门 本团队 工作职责：研发";
                    default->text(NAMES[2]);};
                byte[] data=JSON.writeValueAsBytes(Map.of("parts",List.of(Map.of("text",s,"confidence",.99))));
                x.sendResponseHeaders(200,data.length);x.getResponseBody().write(data);
            }finally{active.decrementAndGet();}
        });
        stub.createContext("/chat/completions",x->{
            try(x){
                String s=JSON.readTree(x.getRequestBody()).at("/messages/1/content").asText();
                sources.add(s);
                String name=Arrays.stream(NAMES).filter(s::contains).findFirst().orElse("");
                var fields=new LinkedHashMap<String,Object>();
                fields.put("name",Map.of("value",name,"evidence",name,"confidence",.98));
                if(s.contains("签署日期：2026-01-01"))
                    fields.put("signedOn",Map.of("value","2026-01-01","evidence","签署日期：2026-01-01","confidence",.98));
                if(s.contains("月薪：8500元"))
                    fields.put("monthlySalary",Map.of("value","8500.00","evidence","月薪：8500元","confidence",.98));
                if(!matchedPhone.isBlank()&&s.contains("手机号："+matchedPhone))
                    fields.put("phone",Map.of("value",matchedPhone,"evidence","手机号："+matchedPhone,"confidence",.98));
                String result=JSON.writeValueAsString(Map.of("isValidEmploymentContract",true,"documentCategory","EMPLOYMENT_CONTRACT",
                    "fields",fields));
                byte[] data=JSON.writeValueAsBytes(Map.of("choices",List.of(Map.of("message",Map.of("content",result)))));
                x.sendResponseHeaders(200,data.length);x.getResponseBody().write(data);
            }
        });
        stub.start();
        for(String key:List.of("app.ai-ocr-url","app.deepseek-url"))props.add(key,()->"http://127.0.0.1:"+stub.getAddress().getPort());
    }
    @AfterAll static void stop(){if(stub!=null)stub.stop(0);}
    @AfterEach void releaseAccount(){db.update("UPDATE users SET account=? WHERE id=?","org-"+admin,admin);}
    @BeforeEach void select(){
        db.update("UPDATE users SET account='intake-admin' WHERE id=?",admin);
        db.update("UPDATE sessions SET web_admin=true WHERE user_id=?",admin);
        sources.clear();
        peak.set(0);
        for(int i=14;i<=17;i++)attempts.set(i,0);
        db.update("UPDATE users SET name=? WHERE id=?",NAMES[0],employee);
    }
    private byte[] image(int width)throws IOException{
        var out=new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(width,10,BufferedImage.TYPE_INT_RGB),"png",out);return out.toByteArray();
    }
    private byte[] pdf(boolean encrypted)throws IOException{
        try(var pdf=new PDDocument();var out=new ByteArrayOutputStream()){
            pdf.addPage(new PDPage());
            pdf.getDocumentInformation().setTitle(Db.id());
            if(encrypted)pdf.protect(new StandardProtectionPolicy("owner","viewer",new AccessPermission()));
            pdf.save(out);return out.toByteArray();
        }
    }
    private byte[] word()throws IOException{
        try(var doc=new XWPFDocument();var out=new ByteArrayOutputStream()){
            doc.createParagraph().createRun().setText("起始段落");
            doc.createTable(1,1).getRow(0).getCell(0).setText(text(NAMES[3]));
            doc.createParagraph().createRun().setText("末尾段落");
            doc.write(out);return out.toByteArray();
        }
    }
    private HttpRequest.Builder req(String path,String actor){
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api"+path))
            .header("Authorization","Bearer "+tokens.get(actor)).timeout(Duration.ofSeconds(60));
    }
    private JsonNode send(int expected,HttpRequest req)throws Exception{
        var res=http.send(req,HttpResponse.BodyHandlers.ofString());
        assertEquals(expected,res.statusCode(),res.body());return JSON.readTree(res.body());
    }
    private JsonNode upload(int expected,String actor,Map<String,byte[]> files)throws Exception{
        return multipart(expected,actor,files,ROOT,"files[]");
    }
    private JsonNode multipart(int expected,String actor,Map<String,byte[]> files,String path,String field)throws Exception{
        var out=new ByteArrayOutputStream();
        String boundary="test-"+Db.id();
        for(var f:files.entrySet()){
            out.write(("--"+boundary+"\r\nContent-Disposition: form-data; name=\""+field+"\"; filename=\""+f.getKey()+"\"\r\nContent-Type: application/octet-stream\r\n\r\n").getBytes());
            out.write(f.getValue());out.write("\r\n".getBytes());
        }
        out.write(("--"+boundary+"--\r\n").getBytes());
        return send(expected,req(path,actor).header("Content-Type","multipart/form-data; boundary="+boundary)
            .POST(HttpRequest.BodyPublishers.ofByteArray(out.toByteArray())).build());
    }
    private JsonNode done(String path)throws Exception{
        for(int n=0;n<240;n++){
            var report=call(200,"GET",path,admin,null);
            if(!Set.of("PARSING","QUEUED").contains(report.path("status").asText()))return report;
            Thread.sleep(200);
        }
        throw new AssertionError("batch timed out");
    }
    private Map<String,Object> input(JsonNode item){
        return new LinkedHashMap<>(Map.of("itemId",item.path("itemId").asText(),"version",item.path("version").asInt(),
            "matchAction",item.path("matchAction").asText(),"contractTitle","人工核对后合同",
            "startsOn","2026-01-01","endsOn","2027-12-31","signedConfirmed",true));
    }
    @org.springframework.beans.factory.annotation.Autowired StorageTestConfiguration.MemoryStorage storage;
    @Test void preEmploymentPreparationDoesNotCreateUserOrAcceptUnsignedBytes()throws Exception{
        long before=db.count("SELECT count(*) FROM users WHERE company_id=?",company);
        var fields=Map.of("employer","测试单位","employee","新员工","term","一年","work","研发","hours","标准工时",
            "pay","按月发放","benefits","社保","protection","劳动保护","termination","协商解除");
        var body=Map.of("title","劳动合同","startsOn","2026-01-01","endsOn","2027-01-01","fields",fields);
        var result=http.send(req("/hr/contracts/prepare",admin).header("Content-Type","application/json")
            .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body))).build(),HttpResponse.BodyHandlers.ofByteArray());
        assertEquals(200,result.statusCode());
        String preparedId=result.headers().firstValue("X-Generated-File-Id").orElseThrow();
        var redownload=http.send(req("/generated-files/"+preparedId,admin).GET().build(),HttpResponse.BodyHandlers.ofByteArray());
        assertEquals(200,redownload.statusCode());assertArrayEquals(result.body(),redownload.body());
        assertEquals(404,http.send(req("/generated-files/"+preparedId,employee).GET().build(),HttpResponse.BodyHandlers.ofByteArray()).statusCode());
        try(var zip=new ZipInputStream(new ByteArrayInputStream(result.body()))){
            assertTrue(zip.getNextEntry().getName().endsWith(".docx"));
            try(var doc=new XWPFDocument(new ByteArrayInputStream(zip.readAllBytes()))){assertTrue(doc.getParagraphs().size()>140);}
            assertTrue(zip.getNextEntry().getName().endsWith(".pdf"));
            var pdf=zip.readAllBytes();
            assertEquals(1,db.count("SELECT count(*) FROM unsigned_contract_hashes WHERE company_id=? AND file_hash=?",company,Db.hash(pdf)));
            var uploaded=multipart(200,admin,Map.of("renamed.pdf",pdf),"/admin/console/employees/"+employee+"/signed-originals","file");
            call(400,"POST","/hr/contracts",admin,Map.of("version",0,"title","待签","employeeId",employee,
                "startsOn","2026-01-01","endsOn","2027-01-01","signedOn","2026-01-01","signedConfirmed",true,"attachmentId",uploaded.get("id").asText()));
        }
        assertEquals(before,db.count("SELECT count(*) FROM users WHERE company_id=?",company));
        assertEquals(0,db.count("SELECT count(*) FROM employee_contracts WHERE company_id=?",company));
    }
    @Test void companyFormalContractTemplateUploadsToOssAndOverridesFallback()throws Exception{
        byte[] customTemplate;
        try(var doc=new XWPFDocument();var out=new ByteArrayOutputStream()){
            doc.createParagraph().createRun().setText("企业正式劳动合同模板（确认版）");
            doc.createParagraph().createRun().setText("第一条 通用法务条款");
            doc.write(out);customTemplate=out.toByteArray();
        }
        multipart(403,employee,Map.of("formal.docx",customTemplate),"/hr/contracts/template","file");
        multipart(400,admin,Map.of("bad.txt","not-a-docx".getBytes(java.nio.charset.StandardCharsets.UTF_8)),"/hr/contracts/template","file");
        var uploaded=multipart(200,admin,Map.of("formal.docx",customTemplate),"/hr/contracts/template","file");
        String version=uploaded.path("templateVersion").asText();
        assertTrue(version.startsWith("custom-"),uploaded.toString());
        var fetched=http.send(req("/hr/contracts/template",admin).GET().build(),HttpResponse.BodyHandlers.ofByteArray());
        assertEquals(200,fetched.statusCode());
        assertEquals(version,fetched.headers().firstValue("X-Template-Version").orElse(""));
        assertArrayEquals(customTemplate,fetched.body());
        var fields=Map.of("employer","测试单位","employee","新员工","term","一年","work","研发","hours","标准工时",
            "pay","按月发放","benefits","社保","protection","劳动保护","termination","协商解除");
        var prepared=http.send(req("/hr/contracts/prepare",admin).header("Content-Type","application/json")
            .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(Map.of("title","正式劳动合同","startsOn","2026-01-01","endsOn","2027-01-01","fields",fields)))).build(),HttpResponse.BodyHandlers.ofByteArray());
        assertEquals(200,prepared.statusCode());
        assertEquals(version,prepared.headers().firstValue("X-Template-Version").orElse(""));
        try(var zip=new ZipInputStream(new ByteArrayInputStream(prepared.body()))){
            assertTrue(zip.getNextEntry().getName().endsWith(".docx"));
            try(var doc=new XWPFDocument(new ByteArrayInputStream(zip.readAllBytes()))){
                String text=doc.getParagraphs().stream().map(p->p.getText()).reduce("",(a,b)->a+"\n"+b);
                assertTrue(text.contains("企业正式劳动合同模板（确认版）"));
                assertTrue(text.contains("测试单位"));
            }
        }
    }
    @Test void signedUploadChecksContentAndReadsBackBeforeReplacing()throws Exception{
        String upload="/admin/console/employees/"+employee+"/signed-originals";
        byte[] first=pdf(false);
        multipart(403,reviewer,Map.of("a.pdf",first),upload,"file");
        multipart(415,admin,Map.of("a.doc",image(11)),upload,"file");
        multipart(422,admin,Map.of("a.pdf",pdf(true)),upload,"file");
        String original=multipart(200,admin,Map.of("a.pdf",first),upload,"file").path("id").asText();
        var body=new HashMap<String,Object>(Map.of("employeeId",employee,"title","合同","startsOn","2026-01-01",
            "endsOn","2027-12-31","signedOn","2026-01-01","signedConfirmed",true,"version",0,"attachmentId",original));
        String path="/hr/contracts/"+call(200,"POST","/hr/contracts",admin,body).path("id").asText();
        body.put("version",1);
        body.put("attachmentId",multipart(200,admin,Map.of("renamed.pdf",first),upload,"file").path("id").asText());
        assertEquals("DUPLICATE_ORIGINAL",call(400,"PUT",path,admin,body).path("code").asText());
        byte[] second=pdf(false);
        String next=multipart(200,admin,Map.of("b.pdf",second),upload,"file").path("id").asText();
        body.put("attachmentId",next);
        String key=Db.str(db.one("SELECT object_key FROM attachments WHERE id=?",next),"object_key");
        storage.objects.put(key,new byte[]{1});
        call(502,"PUT",path,admin,body);
        assertEquals(original,call(200,"GET",path,admin,null).path("attachment_id").asText());
        storage.objects.put(key,second);
        call(200,"PUT",path,admin,body);
        assertArrayEquals(first,http.send(req(path+"/versions/1/original",admin).GET().build(),HttpResponse.BodyHandlers.ofByteArray()).body());
        assertArrayEquals(second,http.send(req(path+"/versions/2/original",admin).GET().build(),HttpResponse.BodyHandlers.ofByteArray()).body());
    }
    @Test void signedScansKeepOriginalAndRenderedVersionTogether() throws Exception {
        String upload="/admin/console/employees/"+employee+"/signed-originals";
        byte[] first=image(17),second=image(31);
        String original=multipart(200,admin,Map.of("first.png",first),upload,"file").path("id").asText();
        var body=new HashMap<String,Object>(Map.of("employeeId",colleague,"title","合同","startsOn","2026-01-01",
            "endsOn","2027-12-31","signedOn","2026-01-01","signedConfirmed",true,"version",0,"attachmentId",original));
        call(400,"POST","/hr/contracts",admin,body);
        body.put("employeeId",employee);
        String path="/hr/contracts/"+call(200,"POST","/hr/contracts",admin,body).path("id").asText();
        String next=multipart(200,admin,Map.of("second.png",second),upload,"file").path("id").asText();
        body.put("version",1);body.put("attachmentId",next);
        String key=Db.str(db.one("SELECT object_key FROM attachments f JOIN signed_original_previews v ON f.id=v.pdf_id WHERE v.original_id=?",next),"object_key");
        var saved=storage.objects.put(key,new byte[]{1});
        call(502,"PUT",path,admin,body);
        assertEquals(original,call(200,"GET",path,admin,null).path("attachment_id").asText());
        storage.objects.put(key,saved);call(200,"PUT",path,admin,body);
        for(int version:List.of(1,2)){
            String url=path+"/versions/"+version;
            var bytes=HttpResponse.BodyHandlers.ofByteArray();
            assertArrayEquals(version==1?first:second,http.send(req(url+"/original",admin).GET().build(),bytes).body());
            var pdf=http.send(req(url+"/pdf",admin).GET().build(),bytes).body();
            assertArrayEquals(pdf,http.send(req(url+"/original?preview=true",admin).GET().build(),bytes).body());
            try(var document=org.apache.pdfbox.Loader.loadPDF(pdf)){
                var resources=document.getPage(0).getResources();
                var image=(org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject)resources.getXObject(resources.getXObjectNames().iterator().next());
                assertEquals(version==1?17:31,image.getWidth());
            }
        }
    }
    @Test void mixedBatchPreservesOrderAndOriginalsAndCommitsAtomically()throws Exception{
        var files=new LinkedHashMap<String,byte[]>();
        files.put("a.png",image(11));files.put("b.png",image(12));files.put("c.pdf",pdf(false));
        files.put("d.docx",word());files.put("receipt.png",image(13));
        String path=ROOT+"/"+upload(202,admin,files).path("batchId").asText();
        call(403,"GET",path,employee,null);
        call(403,"GET",path,reviewer,null);
        var report=done(path);
        assertEquals("REVIEW_READY",report.path("status").asText(),report.toString());
        call(403,"GET",ROOT,employee,null);
        call(403,"GET",ROOT,reviewer,null);
        var recent=call(200,"GET",ROOT,admin,null);
        assertEquals(1,recent.size());
        assertEquals(report.get("batchId"),recent.at("/0/batchId"));
        assertEquals("a.png",recent.at("/0/firstFilename").asText());
        assertFalse(recent.toString().contains(NAMES[0]));
        assertEquals(4,report.path("validCount").asInt(),report.toString());
        assertEquals(1,report.path("ignoredCount").asInt());
        assertEquals(4,sources.size());
        for(String s:sources)assertEquals(1,Arrays.stream(NAMES).filter(s::contains).count());
        for(int i=0;i<4;i++)assertEquals(NAMES[i],report.at("/validItems/"+i+"/fields/name").asText());
        var word=report.at("/validItems/3/ocrExcerpt").asText();
        assertTrue(word.indexOf("起始段落")<word.indexOf(NAMES[3])&&word.indexOf(NAMES[3])<word.indexOf("末尾段落"));
        var events=http.send(req(path+"/events",admin).GET().build(),HttpResponse.BodyHandlers.ofString());
        assertTrue(events.body().contains("batch_done"),events.body());
        var old=input(report.at("/validItems/0"));var fresh=input(report.at("/validItems/1"));
        old.put("matchAction","ATTACH_EXISTING");old.put("employeeId",employee);old.put("employeeVersion",1);
        old.put("manualReason","同名员工已对照原件确认身份");old.put("identityConfirmed",true);
        var user=new LinkedHashMap<String,Object>(Map.of("account","intake.test","phone",uniquePhone(),"name",NAMES[1],
            "gender","女","idCardNumber",uniqueFemaleIdCard(),"password","Fixture-Only-2026",
            "managerId",leader,"departmentId",department,"teamId",team));
        fresh.put("employee",user);fresh.put("duties","负责研发");fresh.put("dutiesVersion",0);
        var body=Map.of("items",List.of(old,fresh));
        var endpoint=req(path+"/commit",admin).header("Content-Type","application/json").header("Idempotency-Key","intake-confirm");
        user.put("account",Db.str(db.one("SELECT account FROM users WHERE id=?",admin),"account"));
        var conflict=send(409,endpoint.POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body))).build());
        assertEquals(fresh.get("itemId"),conflict.path("itemId").asText(),conflict.toString());
        assertEquals(0,db.count("SELECT count(*) FROM employee_contracts WHERE company_id=?",company));
        user.put("account","intake.test");
        var command=endpoint.POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body))).build();
        var result=send(200,command);assertEquals(result,send(200,command));
        assertTrue(call(200,"GET",ROOT,admin,null).isEmpty());
        assertEquals(2,db.count("SELECT count(*) FROM employee_contracts WHERE company_id=?",company));
        var oldContract=call(200,"GET","/hr/contracts/"+result.at("/items/0/contractId").asText(),admin,null);
        assertEquals("2026-01-01",oldContract.path("signed_on").asText());
        assertEquals("8500.00",oldContract.path("monthlySalary").asText());
        String id=result.at("/items/1/employeeId").asText();
        var archive=call(200,"GET","/admin/console/employees/"+id+"/archive",admin,null);
        assertEquals("负责研发",archive.path("duties").asText());
        assertEquals("8500.00",archive.path("salary").asText());
        assertEquals(1,archive.path("salaryVersion").asInt());
        assertFalse(archive.toString().contains("11010519491231002X"));
        var rendered=http.send(req("/hr/contracts/"+result.at("/items/1/contractId").asText()+"/versions/1/pdf",admin).GET().build(),HttpResponse.BodyHandlers.ofByteArray());
        assertEquals(200,rendered.statusCode());
        try(var pdf=org.apache.pdfbox.Loader.loadPDF(rendered.body())){assertEquals(1,pdf.getNumberOfPages());}
        assertEquals("INTAKE",archive.at("/files/1/source").asText());
        String attachment="/attachments/"+archive.at("/files/1/attachmentId").asText();
        assertArrayEquals(files.get("b.png"),http.send(req(attachment,admin).GET().build(),HttpResponse.BodyHandlers.ofByteArray()).body());
        call(404,"GET",attachment,employee,null);
        call(404,"GET","/admin/console/employees/"+foreign+"/archive",admin,null);
    }
    @Test void manualFounderRequiresIdentityAndNoManager() throws Exception {
        var original=image(11);
        String path=ROOT+"/"+upload(202,admin,Map.of("appointment.png",original)).path("batchId").asText();
        var valid=done(path).at("/validItems/0");
        var item=input(valid);
        var download=path+"/items/"+item.get("itemId")+"/original";
        assertArrayEquals(original,http.send(req(download,admin).GET().build(),HttpResponse.BodyHandlers.ofByteArray()).body());
        call(403,"GET",download,employee,null);
        var user=new LinkedHashMap<String,Object>(Map.of("account","appointment.test","phone","13901239986","name","新创始人",
            "gender","男","idCardNumber","110105194912310011","password","Fixture-Only-2026","departmentId",department,"managerId",leader));
        item.put("matchAction","CREATE_NEW");item.put("employee",user);item.put("proofType","FOUNDER_APPOINTMENT");
        item.put("manualReason","已逐页核对任职协议");
        var endpoint=req(path+"/commit",admin).header("Content-Type","application/json").header("Idempotency-Key","manual-founder");
        var body=Map.of("items",List.of(item));
        send(400,endpoint.POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body))).build());
        item.put("identityConfirmed",true);
        send(400,endpoint.POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body))).build());
        assertEquals(0,db.count("SELECT count(*) FROM users WHERE account='appointment.test'"));
        user.remove("managerId");
        var request=endpoint.POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body))).build();
        var result=send(200,request);assertEquals(result,send(200,request));
        var person=result.at("/items/0/employeeId").asText();
        assertEquals("FOUNDER",db.one("SELECT role FROM users WHERE id=?",person).get("role"));
        assertEquals(0,db.count("SELECT count(*) FROM reporting_relations WHERE employee_id=?",person));
        assertEquals(1,db.count("SELECT count(*) FROM employee_contracts WHERE employee_id=? AND proof_type='FOUNDER_APPOINTMENT'",person));
    }
    @Test void failedExtractionCannotUseManualSignedDate()throws Exception{
        var path=ROOT+"/"+upload(202,admin,Map.of("unreadable.png",image(14))).path("batchId").asText();
        var item=input(done(path).at("/failedItems/0"));
        item.put("matchAction","CREATE_NEW");
        item.put("employee",newEmployee("failed.cover",uniquePhone(),uniqueFemaleIdCard(),NAMES[2]));
        item.put("proofType","EMPLOYMENT_CONTRACT");
        item.put("manualReason","原件清晰但自动识别失败");
        item.put("identityConfirmed",true);
        var noDate=postCommit(400,path,item,"failed-no-cover-date");
        assertEquals("SIGNED_DATE_NOT_FOUND",noDate.path("code").asText(),noDate.toString());
        item.put("signedOn","2026-01-01");
        var manualDate=postCommit(400,path,item,"failed-manual-cover-date");
        assertEquals("SIGNED_DATE_AUTO_ONLY",manualDate.path("code").asText(),manualDate.toString());
        assertEquals(0,db.count("SELECT count(*) FROM users WHERE account='failed.cover'"));
        assertEquals(0,db.count("SELECT count(*) FROM employee_contracts WHERE company_id=?",company));
    }
    @Test void serializesExtractionAndRetriesOnlyTransientOcrFailures()throws Exception{
        var started=upload(202,admin,Map.of("busy.png",image(15),"invalid.png",image(16),"reset.png",image(17)));
        var report=done(ROOT+"/"+started.path("batchId").asText());
        assertEquals(1,peak.get());
        assertEquals(2,attempts.get(15));
        assertEquals(1,attempts.get(16));
        assertEquals(2,attempts.get(17));
        assertEquals(2,report.path("validCount").asInt(),report.toString());
        assertEquals(1,report.path("failedCount").asInt());
        assertEquals("invalid.png",report.at("/failedItems/0/filename").asText());
        assertEquals(2,sources.size());
        assertEquals(3,db.count("SELECT count(*) FROM attachments WHERE company_id=? AND contract_intake",company));
        assertEquals(0,db.count("SELECT count(*) FROM employee_contracts WHERE company_id=?",company));
        db.update("UPDATE hr_contract_intake_batches SET expires_at=now() WHERE id=?",started.path("batchId").asText());
        assertTrue(call(200,"GET",ROOT,admin,null).isEmpty());
        call(404,"GET",ROOT+"/"+started.path("batchId").asText(),admin,null);
    }
    @Test void rejectsLegacyMacroAndEncryptedDocumentsAndHandlesEmptyBatch()throws Exception{
        upload(403,employee,Map.of("x.png",image(11)));
        upload(415,admin,Map.of("x.doc",word()));
        upload(422,admin,Map.of("x.pdf",pdf(true)));
        var bytes=new ByteArrayOutputStream();
        try(var zip=new ZipOutputStream(bytes)){
            zip.putNextEntry(new ZipEntry("word/vbaProject.bin"));zip.write(42);
        }
        upload(422,admin,Map.of("x.docx",bytes.toByteArray()));
        assertEquals(0,db.count("SELECT count(*) FROM attachments WHERE company_id=?",company));
        var started=upload(202,admin,Map.of("receipt.png",image(13),"offline.png",image(14)));
        var end=done(ROOT+"/"+started.path("batchId").asText());
        assertEquals("EMPTY",end.path("status").asText());
        assertEquals(1,end.path("ignoredCount").asInt());
        assertTrue(end.at("/failedItems/0/rejectReason").asText().contains("不可用"));
        assertEquals(2,attempts.get(14));
        assertTrue(sources.isEmpty());
    }
    private Map<String,Object> newEmployee(String account,String phone,String idCard,String name){
        return new LinkedHashMap<>(Map.of("account",account,"phone",phone,"name",name,"gender","女",
            "idCardNumber",idCard,"password","Fixture-Only-2026","managerId",leader,
            "departmentId",department,"teamId",team));
    }
    private static String uniquePhone(){
        return "139"+String.format("%08d",Math.floorMod(PHONE_SEQUENCE.getAndIncrement(),90_000_000)+10_000_000);
    }
    private static String uniqueFemaleIdCard(){
        int sequence=Math.floorMod(ID_SEQUENCE.getAndAdd(2),1000);
        String base="11010519900101"+String.format("%03d",sequence);
        int[] weights={7,9,10,5,8,4,2,1,6,3,7,9,10,5,8,4,2};
        int sum=0;
        for(int i=0;i<17;i++)sum+=(base.charAt(i)-'0')*weights[i];
        return base+"10X98765432".charAt(sum%11);
    }
    private JsonNode postCommit(int expected,String path,Map<String,Object> item,String key)throws Exception{
        var request=req(path+"/commit",admin).header("Content-Type","application/json")
            .header("Idempotency-Key",key)
            .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(Map.of("items",List.of(item)))))
            .build();
        return send(expected,request);
    }
    @Test void reimportedArchivedOriginalIsRejectedBeforeCreatingEmployeeOrContract()throws Exception{
        var firstPath=ROOT+"/"+upload(202,admin,Map.of("archived.png",image(11))).path("batchId").asText();
        var firstItem=input(done(firstPath).at("/validItems/0"));
        firstItem.put("employee",newEmployee("archive.first",uniquePhone(),uniqueFemaleIdCard(),NAMES[0]));
        firstItem.put("identityConfirmed",true);
        var first=postCommit(200,firstPath,firstItem,"archive-first");
        String employeeId=first.at("/items/0/employeeId").asText(),contractId=first.at("/items/0/contractId").asText();
        String attachment=call(200,"GET","/admin/console/employees/"+employeeId+"/archive",admin,null)
            .at("/files/1/attachmentId").asText();
        byte[] archived=http.send(req("/attachments/"+attachment,admin).GET().build(),HttpResponse.BodyHandlers.ofByteArray()).body();
        long users=db.count("SELECT count(*) FROM users WHERE company_id=?",company);
        long contracts=db.count("SELECT count(*) FROM employee_contracts WHERE company_id=?",company);
        var secondPath=ROOT+"/"+upload(202,admin,Map.of("downloaded-again.png",archived)).path("batchId").asText();
        var secondItem=input(done(secondPath).at("/validItems/0"));
        secondItem.put("employee",newEmployee("archive.duplicate",uniquePhone(),uniqueFemaleIdCard(),NAMES[0]));
        secondItem.put("identityConfirmed",true);
        var conflict=postCommit(400,secondPath,secondItem,"archive-duplicate");
        assertEquals("DUPLICATE_ORIGINAL",conflict.path("code").asText(),conflict.toString());
        assertEquals(secondItem.get("itemId"),conflict.path("itemId").asText());
        assertTrue(conflict.path("message").asText().contains("员工“合同甲”"),conflict.toString());
        assertEquals(users,db.count("SELECT count(*) FROM users WHERE company_id=?",company));
        assertEquals(contracts,db.count("SELECT count(*) FROM employee_contracts WHERE company_id=?",company));
        assertEquals(contractId,db.one("SELECT id FROM employee_contracts WHERE employee_id=?",employeeId).get("id"));
        assertEquals("REVIEW_READY",call(200,"GET",secondPath,admin,null).path("status").asText());
    }
    @Test void createNewRejectsMatchedIdentityAndAccountAndRequiresSameNameConfirmation()throws Exception{
        String existingPhone=uniquePhone(),existingCard=uniqueFemaleIdCard();
        db.update("UPDATE users SET phone=?,id_card_number=?,name=? WHERE id=?",existingPhone,existingCard,NAMES[0],employee);
        var path=ROOT+"/"+upload(202,admin,Map.of("conflict.png",image(11))).path("batchId").asText();
        var report=done(path);
        assertTrue(report.at("/validItems/0/fields/sameNameOnly").asBoolean());
        assertTrue(report.at("/validItems/0/matchedEmployeeId").isNull());
        var item=input(report.at("/validItems/0"));
        item.put("identityConfirmed",true);
        item.put("employee",newEmployee("phone.conflict",existingPhone,uniqueFemaleIdCard(),NAMES[0]));
        assertEquals("PHONE_MATCHED",postCommit(409,path,item,"phone-conflict").path("code").asText());
        item.put("employee",newEmployee("card.conflict",uniquePhone(),existingCard,NAMES[0]));
        assertEquals("ID_CARD_MATCHED",postCommit(409,path,item,"card-conflict").path("code").asText());
        item.put("employee",newEmployee("intake-admin",uniquePhone(),uniqueFemaleIdCard(),NAMES[0]));
        assertEquals("ACCOUNT_TAKEN",postCommit(409,path,item,"account-conflict").path("code").asText());
        db.update("UPDATE users SET status='DISABLED' WHERE id=?",employee);
        item.put("employee",newEmployee("inactive.manual",existingPhone,uniqueFemaleIdCard(),NAMES[0]));
        assertEquals("EMPLOYEE_INACTIVE",postCommit(409,path,item,"inactive-manual").path("code").asText());
        assertEquals(0,db.count("SELECT count(*) FROM users WHERE account='inactive.manual'"));
        db.update("UPDATE users SET status='ACTIVE' WHERE id=?",employee);
        var sameName=newEmployee("same.name",uniquePhone(),uniqueFemaleIdCard(),NAMES[0]);
        item.put("employee",sameName);
        item.remove("identityConfirmed");
        assertEquals("SAME_NAME_ONLY",postCommit(409,path,item,"same-name-confirm").path("code").asText());
        long before=db.count("SELECT count(*) FROM users WHERE company_id=?",company);
        item.put("identityConfirmed",true);
        var result=postCommit(200,path,item,"same-name-confirmed");
        assertEquals(before+1,db.count("SELECT count(*) FROM users WHERE company_id=?",company));
        assertEquals(NAMES[0],db.one("SELECT name FROM users WHERE id=?",result.at("/items/0/employeeId").asText()).get("name"));
    }
    @Test void extractedCoverDateAndSalaryCreateProfileWithoutManualInput()throws Exception{
        var path=ROOT+"/"+upload(202,admin,Map.of("cover.png",image(12))).path("batchId").asText();
        var item=input(done(path).at("/validItems/0"));
        item.put("employee",newEmployee("cover.extracted",uniquePhone(),uniqueFemaleIdCard(),NAMES[1]));
        assertEquals("2026-01-01",call(200,"GET",path,admin,null).at("/validItems/0/fields/signedOn").asText());
        assertEquals("8500.00",call(200,"GET",path,admin,null).at("/validItems/0/fields/monthlySalary").asText());
        item.put("monthlySalary","not-a-number");
        var invalidSalary=postCommit(400,path,item,"bad-salary");
        assertEquals("INVALID_SALARY",invalidSalary.path("code").asText());
        assertEquals(0,db.count("SELECT count(*) FROM users WHERE account='cover.extracted'"));
        item.remove("monthlySalary");
        var result=postCommit(200,path,item,"cover-ok");
        String contractId=result.at("/items/0/contractId").asText(),employeeId=result.at("/items/0/employeeId").asText();
        var contract=call(200,"GET","/hr/contracts/"+contractId,admin,null);
        assertEquals("2026-01-01",contract.path("signed_on").asText());
        assertEquals("8500.00",contract.path("monthlySalary").asText());
        var archive=call(200,"GET","/admin/console/employees/"+employeeId+"/archive",admin,null);
        assertEquals("8500.00",archive.path("salary").asText());
        assertEquals(1,archive.path("salaryVersion").asInt());
    }
    @Test void missingExtractedCoverDateBlocksIntakeCommit()throws Exception{
        var path=ROOT+"/"+upload(202,admin,Map.of("no-date.png",image(19))).path("batchId").asText();
        var report=done(path);
        var item=input(report.at("/validItems/0"));
        item.put("employee",newEmployee("no.cover.date",uniquePhone(),uniqueFemaleIdCard(),NAMES[2]));
        var error=postCommit(400,path,item,"no-cover-date");
        assertEquals("SIGNED_DATE_NOT_FOUND",error.path("code").asText(),error.toString());
        assertEquals(0,db.count("SELECT count(*) FROM users WHERE account='no.cover.date'"));
        assertEquals(0,db.count("SELECT count(*) FROM employee_contracts WHERE company_id=?",company));
    }
    @Test void extractedPhoneMatchBlocksNewEmployeeAndAllowsMatchedExistingAttach()throws Exception{
        matchedPhone=uniquePhone();
        db.update("UPDATE users SET phone=? WHERE id=?",matchedPhone,employee);
        var path=ROOT+"/"+upload(202,admin,Map.of("matched.png",image(18))).path("batchId").asText();
        var report=done(path);
        assertEquals(employee,report.at("/validItems/0/matchedEmployeeId").asText());
        var item=input(report.at("/validItems/0"));
        db.update("UPDATE users SET status='DISABLED' WHERE id=?",employee);
        item.put("matchAction","CREATE_NEW");
        item.put("identityConfirmed",true);
        item.put("employee",newEmployee("matched.new",uniquePhone(),uniqueFemaleIdCard(),NAMES[2]));
        assertEquals("EMPLOYEE_INACTIVE",postCommit(409,path,item,"matched-inactive").path("code").asText());
        assertEquals(0,db.count("SELECT count(*) FROM users WHERE account='matched.new'"));
        db.update("UPDATE users SET status='ACTIVE' WHERE id=?",employee);
        assertEquals("PHONE_MATCHED",postCommit(409,path,item,"matched-new").path("code").asText());
        assertEquals(0,db.count("SELECT count(*) FROM users WHERE account='matched.new'"));
        item.remove("employee");item.remove("identityConfirmed");
        item.put("matchAction","ATTACH_EXISTING");item.put("employeeId",employee);item.put("employeeVersion",1);
        var attached=postCommit(200,path,item,"matched-attach");
        assertEquals(employee,attached.at("/items/0/employeeId").asText());
        assertEquals(employee,db.one("SELECT employee_id FROM employee_contracts WHERE id=?",attached.at("/items/0/contractId").asText()).get("employee_id"));
    }
    @Test void attachExistingRejectsInactiveEmployeeAndProofRoleMismatchWithoutSideEffects()throws Exception{
        matchedPhone=uniquePhone();
        db.update("UPDATE users SET phone=? WHERE id=?",matchedPhone,employee);
        var path=ROOT+"/"+upload(202,admin,Map.of("boundary.png",image(18))).path("batchId").asText();
        var item=input(done(path).at("/validItems/0"));
        item.put("matchAction","ATTACH_EXISTING");
        item.put("employeeId",employee);
        item.put("employeeVersion",1);
        db.update("UPDATE users SET status='DISABLED' WHERE id=?",employee);
        assertEquals("EMPLOYEE_INACTIVE",postCommit(409,path,item,"inactive-employee").path("code").asText());
        db.update("UPDATE users SET status='ACTIVE' WHERE id=?",employee);
        item.put("proofType","FOUNDER_APPOINTMENT");
        item.put("identityConfirmed",true);
        assertEquals("PROOF_ROLE_MISMATCH",postCommit(409,path,item,"proof-role").path("code").asText());
        assertEquals(0,db.count("SELECT count(*) FROM employee_contracts WHERE company_id=?",company));
    }
}
