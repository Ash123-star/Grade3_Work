package cn.workpanel.module.commerce;

import cn.workpanel.support.IntegrationTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "app.admin-account=integration-admin","app.admin-password=Initial-test-password-2026",
    "app.admin-phone=13900000001","app.web-admin-account=commerce-v4","app.jobs-enabled=false"})
@org.springframework.context.annotation.Import(cn.workpanel.module.attachment.StorageTestConfiguration.class)
class CommerceIntegrationTest extends IntegrationTestSupport {
    @Test void oldImportsAndManualDebitsAreClosedEvenForDesignatedWebAdmin() throws Exception {
        db.update("UPDATE users SET account='commerce-v4' WHERE id=?",admin);
        db.update("UPDATE sessions SET web_admin=true WHERE user_id=?",admin);
        for(String who:List.of(admin,employee,founder)){
            for(String path:List.of("/orders","/members","/overview","/imports/template","/orders/export","/member-value-audit/accounts"))
                call(404,"GET","/commerce"+path,who,null);
            for(String path:List.of("/imports","/imports/orders/preview","/imports/sheets/x/confirm","/member-value/x/debits",
                    "/member-value/x/debits/y/reversal","/member-value/x/imports/y/external-use","/member-value-audit/accounts/x/activities"))
                call(404,"POST","/commerce"+path,who,Map.of("amount","1.00"));
        }
        assertEquals(0,db.count("SELECT count(*) FROM commerce_imports WHERE company_id=?",company));
        assertEquals(0,db.count("SELECT count(*) FROM customer_member_periods WHERE company_id=?",company));
    }
    @Test void onlyDesignatedWebSessionCanDownloadSourceTemplate() throws Exception {
        String url="/commerce/imports/member-orders/template";
        call(403,"GET",url,admin,null);call(403,"GET",url,founder,null);
        db.update("UPDATE users SET account='commerce-v4' WHERE id=?",admin);
        try {
            db.update("UPDATE sessions SET web_admin=true WHERE user_id=?",admin);
            var req=java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://127.0.0.1:"+port+"/api"+url))
                .header("Authorization","Bearer "+tokens.get(admin)).GET().build();
            var response=http.send(req,java.net.http.HttpResponse.BodyHandlers.ofByteArray());
            assertEquals(200,response.statusCode());
            try(var book=new org.apache.poi.xssf.usermodel.XSSFWorkbook(new java.io.ByteArrayInputStream(response.body()))){
                assertEquals(1,book.getNumberOfSheets());var sheet=book.getSheetAt(0);
                assertEquals(cn.workpanel.module.commerce.domain.MemberOrderSheet.SHEET,sheet.getSheetName());
                assertEquals(20,sheet.getRow(0).getLastCellNum());assertEquals(0,sheet.getLastRowNum());
            }
        } finally { clearDesignation(); }
    }
    @org.junit.jupiter.api.AfterEach void clearDesignation(){db.update("UPDATE users SET account=? WHERE id=?","org-"+admin,admin);}
    private String setupCustomer()throws Exception{
        db.update("UPDATE users SET account='commerce-v4' WHERE id=?",admin);
        db.update("UPDATE sessions SET web_admin=true WHERE user_id=?",admin);
        return call(201,"POST","/customers",founder,Map.of("name","林宁","kind","INDIVIDUAL")).path("id").asText();
    }
    private final java.time.LocalDate day=java.time.LocalDate.now(java.time.ZoneId.of("Asia/Shanghai"));
    private List<String> row(String id,String name,int days,String flag,String amount){
        var values=Map.of("用户名称","平台昵称","会员备注",name,"订单编号",id,"是否中奖",flag,"订单金额",amount,"实付金额","0",
            "会员权益已省金额","555","会员到期日",day.plusDays(days).toString());
        return cn.workpanel.module.commerce.domain.MemberOrderSheet.HEADERS.stream().map(h->values.getOrDefault(h,"")).toList();
    }
    private byte[] sheet(List<List<String>> rows){
        return cn.workpanel.shared.application.SpreadsheetFiles.write("orders","xlsx",
            cn.workpanel.module.commerce.domain.MemberOrderSheet.HEADERS,rows,cn.workpanel.module.commerce.domain.MemberOrderSheet.SHEET).bytes();
    }
    private com.fasterxml.jackson.databind.JsonNode upload(int expected,byte[] bytes,String token,String key,String who)throws Exception{
        var out=new java.io.ByteArrayOutputStream();
        out.write("--test\r\nContent-Disposition: form-data; name=\"file\"; filename=\"a.xlsx\"\r\nContent-Type: application/octet-stream\r\n\r\n".getBytes());
        out.write(bytes);
        if(token!=null)out.write(("\r\n--test\r\nContent-Disposition: form-data; name=\"previewToken\"\r\n\r\n"+token).getBytes());
        out.write("\r\n--test--\r\n".getBytes());
        var req=java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://127.0.0.1:"+port+"/api/commerce/imports/member-orders/"+(token==null?"preview":"confirm")))
            .header("Content-Type","multipart/form-data; boundary=test").header("Authorization","Bearer "+tokens.get(who));
        if(key!=null)req.header("Idempotency-Key",key);
        var r=http.send(req.POST(java.net.http.HttpRequest.BodyPublishers.ofByteArray(out.toByteArray())).build(),java.net.http.HttpResponse.BodyHandlers.ofString());
        if(expected==0)return JSON.valueToTree(r.statusCode());
        assertEquals(expected,r.statusCode(),r.body());return JSON.readTree(r.body());
    }
    private String preview(byte[] file)throws Exception{
        var result=upload(200,file,null,null,admin);assertTrue(result.path("confirmable").asBoolean(),result.toString());
        return result.path("previewToken").asText();
    }
    @Test void confirmationDeduplicatesAndCapsWithoutResettingBanquet()throws Exception{
        String customer=setupCustomer();
        var a=row("0001","林宁",30,"是","9800");var b=row("0002","林宁",30,"否","7000");
        byte[] file=sheet(List.of(a,b,a,row("003","未建档",30,"是","99")));
        String token=preview(file);assertEquals(0,db.count("SELECT count(*) FROM customer_member_periods WHERE company_id=?",company));
        upload(403,file,token,"wrong",employee);
        var receipt=upload(200,file,token,"first",admin);assertEquals(2,receipt.path("imported").asInt());
        assertEquals("9800.00",receipt.path("deducted").asText());assertEquals(1,receipt.path("skipped").asInt());
        String batchId=receipt.path("batchId").asText();
        assertFalse(receipt.path("archiveAttachmentId").asText().isBlank());
        var archived=http.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://127.0.0.1:"+port+"/api/commerce/imports/member-orders/batches/"+batchId+"/file"))
            .header("Authorization","Bearer "+tokens.get(admin)).GET().build(),java.net.http.HttpResponse.BodyHandlers.ofByteArray());
        assertEquals(200,archived.statusCode());assertArrayEquals(file,archived.body());
        call(403,"GET","/commerce/imports/member-orders/batches/"+batchId+"/file",employee,null);
        call(404,"GET","/commerce/imports/member-orders/batches/missing-batch/file",admin,null);
        assertEquals(receipt,upload(200,file,token,"first",admin));
        assertFalse(upload(200,sheet(List.of(b,a)),null,null,admin).path("confirmable").asBoolean());
        assertEquals(1,db.count("SELECT count(*) FROM customers WHERE company_id=?",company));
        assertEquals("200.00",call(200,"GET","/customer-operations/members",admin,null).at("/items/0/balance").asText());
        db.update("INSERT INTO customer_progress(id,company_id,customer_id,stage,actor_id) VALUES (?,?,?,'宴请',?)",customer,company,customer,employee);
        db.update("UPDATE customer_member_periods SET used_at=now(),used_progress=? WHERE customer_id=?",customer,customer);
        byte[] next=sheet(List.of(a,row("0003","林宁",30,"是","300")));
        var nextToken=preview(next);upload(409,next,nextToken,"first",admin);
        assertEquals("200.00",upload(200,next,nextToken,"second",admin).path("deducted").asText());
        assertEquals(1,db.count("SELECT count(*) FROM customer_member_periods WHERE customer_id=? AND remaining=0 AND redeemed=10000 AND paid=0 AND used_at IS NOT NULL",customer));
        assertEquals(3,db.count("SELECT count(*) FROM member_import_orders WHERE company_id=?",company));
        assertEquals("10000.00",call(200,"GET","/customer-operations",admin,null).at("/wallet/total").asText());
        for(var invalid:List.of(row("0001","林宁",30,"否","9800"),row("0004","林宁",31,"是","1"),row("0005","林宁",30,"2","1"))){
            var problem=sheet(List.of(invalid));assertEquals("ERROR",upload(200,problem,null,null,admin).at("/decisions/0/action").asText());
            upload(409,problem,nextToken,"invalid",admin);
        }
    }
    @Test void expiredMembershipRenewsOnceAndKeepsHistory()throws Exception{
        String customer=setupCustomer();
        db.update("INSERT INTO customer_member_periods(id,company_id,customer_id,member_no,starts_on,ends_on,source_ref,remaining) VALUES (?,?,?,'MEMBER01',current_date-50,current_date-2,'old',77)",customer,company,customer);
        var file=sheet(List.of(row("renew","林宁",60,"否","120")));
        assertEquals(1,upload(200,file,preview(file),"renew",admin).path("renewed").asInt());
        assertEquals(1,db.count("SELECT count(*) FROM customer_member_periods WHERE customer_id=? AND member_no='MEMBER01' AND remaining=10000 AND used_at IS NULL",customer));
        assertEquals(2,call(200,"GET","/customer-operations/members/"+customer+"/periods",admin,null).path("total").asInt());
    }
    @Test void concurrentConfirmationsAndStaleBatchAreAtomic()throws Exception{
        setupCustomer();var file=sheet(List.of(row("one","林宁",30,"是","55")));
        var batch=sheet(List.of(row("two","林宁",30,"否","80"),row("three","林宁",30,"是","55")));
        String token=preview(file),stale=preview(batch);
        upload(409,batch,token,"wrongFile",admin);
        try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)){
            var x=pool.submit(()->upload(0,file,token,"a",admin).asInt());
            var y=pool.submit(()->upload(0,file,token,"b",admin).asInt());
            assertEquals(Set.of(200,409),Set.of(x.get(),y.get()));
        }
        upload(409,batch,stale,"stale",admin);
        assertEquals(1,db.count("SELECT count(*) FROM member_import_orders WHERE company_id=?",company));
        assertEquals(1,db.count("SELECT count(*) FROM audit_records WHERE company_id=? AND type='MEMBER_ORDERS_CONFIRMED'",company));
    }
    @Test void sameNameAndConflictingRowsNeverBecomeMembers()throws Exception{
        String id=setupCustomer();
        var order=row("one","林宁",30,"是","300");
        byte[] original=sheet(List.of(order));String token=preview(original);
        for(var other:List.of(row("one","林宁",30,"否","300"),row("one","林宁",30,"是","200"),
                row("one","未建档",30,"是","300"),row("two","林宁",40,"否","0"))){
            var result=upload(200,sheet(List.of(order,other)),null,null,admin);
            assertFalse(result.path("confirmable").asBoolean(true));
        }
        db.update("INSERT INTO customers(id,company_id,kind,name,created_by) VALUES (?,?,'INDIVIDUAL','林宁',?)",id+"x",company,founder);
        assertEquals("ERROR",upload(200,original,null,null,admin).at("/decisions/0/action").asText());
        upload(409,original,token,"stale",admin);
        assertEquals(0,db.count("SELECT count(*) FROM member_import_batches WHERE company_id=?",company));
    }
    @Test void failureDuringSecondPostingRollsBackEntireBatch()throws Exception{
        setupCustomer();
        var file=sheet(List.of(row("post1","林宁",30,"是","100"),row("post2","林宁",30,"否","100")));
        String token=preview(file);
        // Simulate a database rejection after the first posting in this isolated company.
        db.update("ALTER TABLE member_import_orders ADD CONSTRAINT test_post_failure CHECK (order_no<>'post2')");
        try {
            int status=upload(0,file,token,"retry",admin).asInt();assertTrue(status>=400);
            for(String table:List.of("customer_member_periods","member_import_batches","member_import_orders"))
                assertEquals(0,db.count("SELECT count(*) FROM "+table+" WHERE company_id=?",company));
        } finally {db.update("ALTER TABLE member_import_orders DROP CONSTRAINT test_post_failure");}
        assertEquals(2,upload(200,file,token,"retry",admin).path("imported").asInt());
    }
}
