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
    "app.admin-phone=13900000001","app.jobs-enabled=false","app.ai-ocr-enabled=true","app.deepseek-key=fixture"})
@Import(StorageTestConfiguration.class)
class ContractIntakeIntegrationTest extends IntegrationTestSupport {
    private static final String ROOT="/admin/console/contracts/intake";
    private static final String[] NAMES={"合同甲","合同乙","合同丙","合同丁"};
    private static final Queue<String> sources=new ConcurrentLinkedQueue<>();
    private static final AtomicInteger active=new AtomicInteger(),peak=new AtomicInteger();
    private static final AtomicIntegerArray attempts=new AtomicIntegerArray(18);
    private static HttpServer stub;
    private static String text(String name){
        return "劳动合同 甲方：示例公司 乙方："+name+" 合同期限一年 工作岗位：工程师 部门：本部门 本团队 工作职责：研发";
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
                String s=switch(w){case 11->text(NAMES[0]);case 12->text(NAMES[1]);case 13->"小票";default->text(NAMES[2]);};
                byte[] data=JSON.writeValueAsBytes(Map.of("parts",List.of(Map.of("text",s,"confidence",.99))));
                x.sendResponseHeaders(200,data.length);x.getResponseBody().write(data);
            }finally{active.decrementAndGet();}
        });
        stub.createContext("/chat/completions",x->{
            try(x){
                String s=JSON.readTree(x.getRequestBody()).at("/messages/1/content").asText();
                sources.add(s);
                String name=Arrays.stream(NAMES).filter(s::contains).findFirst().orElse("");
                String result=JSON.writeValueAsString(Map.of("isValidEmploymentContract",true,"documentCategory","EMPLOYMENT_CONTRACT",
                    "fields",Map.of("name",Map.of("value",name,"evidence",name,"confidence",.98))));
                byte[] data=JSON.writeValueAsBytes(Map.of("choices",List.of(Map.of("message",Map.of("content",result)))));
                x.sendResponseHeaders(200,data.length);x.getResponseBody().write(data);
            }
        });
        stub.start();
        for(String key:List.of("app.ai-ocr-url","app.deepseek-url"))props.add(key,()->"http://127.0.0.1:"+stub.getAddress().getPort());
    }
    @AfterAll static void stop(){if(stub!=null)stub.stop(0);}
    @BeforeEach void select(){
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
        var out=new ByteArrayOutputStream();
        String boundary="test-"+Db.id();
        for(var f:files.entrySet()){
            out.write(("--"+boundary+"\r\nContent-Disposition: form-data; name=\"files[]\"; filename=\""+f.getKey()+"\"\r\nContent-Type: application/octet-stream\r\n\r\n").getBytes());
            out.write(f.getValue());out.write("\r\n".getBytes());
        }
        out.write(("--"+boundary+"--\r\n").getBytes());
        return send(expected,req(ROOT,actor).header("Content-Type","multipart/form-data; boundary="+boundary)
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
            "startsOn","2026-01-01","endsOn","2027-12-31"));
    }
    @Test void mixedBatchPreservesOrderAndOriginalsAndCommitsAtomically()throws Exception{
        var files=new LinkedHashMap<String,byte[]>();
        files.put("a.png",image(11));files.put("b.png",image(12));files.put("c.pdf",pdf(false));
        files.put("d.docx",word());files.put("receipt.png",image(13));
        String path=ROOT+"/"+upload(202,admin,files).path("batchId").asText();
        call(403,"GET",path,employee,null);
        call(404,"GET",path,reviewer,null);
        var report=done(path);
        assertEquals("REVIEW_READY",report.path("status").asText(),report.toString());
        call(403,"GET",ROOT,employee,null);
        assertTrue(call(200,"GET",ROOT,reviewer,null).isEmpty());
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
        old.put("employeeId",employee);old.put("employeeVersion",1);
        var user=new LinkedHashMap<String,Object>(Map.of("account","intake.test","phone","13901239987","name",NAMES[1],
            "gender","女","idCardNumber","11010519491231002X","password","Fixture-Only-2026",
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
        String id=result.at("/items/1/employeeId").asText();
        var archive=call(200,"GET","/admin/console/employees/"+id+"/archive",admin,null);
        assertEquals("负责研发",archive.path("duties").asText());
        assertFalse(archive.toString().contains("11010519491231002X"));
        assertEquals("INTAKE",archive.at("/files/1/source").asText());
        String attachment="/attachments/"+archive.at("/files/1/attachmentId").asText();
        assertArrayEquals(files.get("b.png"),http.send(req(attachment,admin).GET().build(),HttpResponse.BodyHandlers.ofByteArray()).body());
        call(403,"GET",attachment,employee,null);
        call(404,"GET","/admin/console/employees/"+foreign+"/archive",admin,null);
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
}
