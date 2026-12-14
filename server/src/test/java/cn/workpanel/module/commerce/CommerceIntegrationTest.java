package cn.workpanel.module.commerce;

import cn.workpanel.core.Db;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "app.admin-account=integration-admin", "app.admin-password=Initial-test-password-2026",
        "app.admin-phone=13900000001", "app.deepseek-key=local-mock-only", "app.jobs-enabled=false"
})
class CommerceIntegrationTest {
    private static final String SOURCE_ACCOUNT="member-source-"+Db.id();
    @org.springframework.boot.test.context.TestConfiguration
    static class SourceAccountConfig {
        @org.springframework.context.annotation.Bean @org.springframework.context.annotation.Primary
        cn.workpanel.shared.application.DesignatedAdministrator designatedSourceAdmin(Db db){
            return new cn.workpanel.module.organization.infrastructure.HrAdministrator(db,SOURCE_ACCOUNT);
        }
    }
    @LocalServerPort int port;
    @Autowired Db db;
    @Autowired ObjectMapper json;
    private final HttpClient http = HttpClient.newHttpClient();
    private String company;
    private String otherCompany;
    private String admin;
    private String otherAdmin;
    private String employee;
    private String pending;
    private String initialPassword;

    private static final String ORDERED = "2026-11-24T00:00:00+08:00";
    private static final String UPDATED = "2026-11-24T01:00:00+08:00";

    @BeforeEach
    void fixtures() {
        company = tenant();
        otherCompany = tenant();
        admin = user(company, "ADMIN", "ACTIVE", false);
        otherAdmin = user(otherCompany, "ADMIN", "ACTIVE", false);
        employee = user(company, "EMPLOYEE", "ACTIVE", false);
        pending = user(company, "EMPLOYEE", "PENDING", false);
        initialPassword = user(company, "ADMIN", "ACTIVE", true);
    }

    @Test
    void importsThenReconcilesOverviewDetailsAndCustomerBinding() throws Exception {
        var file = Map.of("members", List.of(member("m-1")), "orders", List.of(
                order("order-a", "m-1", "PAID", "CNY", "0.10", ORDERED, UPDATED),
                order("order-b", null, "PAID", "CNY", "0.20", ORDERED, UPDATED),
                order("order-c", "m-1", "REFUNDED", "USD", "4", ORDERED, UPDATED),
                order("order-outside", null, "PAID", "CNY", "900", "2026-11-24T16:00:00Z", "2026-11-24T16:00:00Z")));
        var receipt = upload(200, admin, json.writeValueAsString(file));
        assertEquals(1, receipt.path("members").path("applied").asInt());
        assertEquals(4, receipt.path("orders").path("applied").asInt());
        assertFalse(receipt.path("replayed").asBoolean());
        var export=http.send(request("/commerce/orders/export?format=csv&currency=USD",admin).GET().build(),HttpResponse.BodyHandlers.ofString());
        assertEquals(200,export.statusCode(),export.body());assertTrue(export.body().contains("order-c"));assertFalse(export.body().contains("order-b"));
        assertTrue(export.body().contains("已退款"));assertTrue(export.body().contains("2026-11-24 00:00:00"));
        assertEquals(403,http.send(request("/commerce/orders/export?format=csv",employee).GET().build(),HttpResponse.BodyHandlers.ofString()).statusCode());
        assertTrue(receipt.path("sha256").asText().matches("[0-9a-f]{64}"));

        String day = "from=2026-11-24&to=2026-11-24";
        var overview = get(200, "/commerce/overview?" + day, admin);
        assertEquals(3, overview.path("orderCount").asInt());
        var paid = overview.path("groups").get(0);
        assertEquals("PAID", paid.path("status").asText());
        assertEquals("CNY", paid.path("currency").asText());
        assertEquals("0.3000", paid.path("amount").asText());
        assertEquals("4.0000", overview.path("groups").get(1).path("amount").asText());

        String drill = "/commerce/orders?" + day + "&status=PAID&currency=CNY&limit=1";
        var firstPage = get(200, drill, admin);
        var secondPage = get(200, drill + "&cursor=" + firstPage.path("nextCursor").asText(), admin);
        assertEquals(2, firstPage.path("total").asInt());
        var first = firstPage.path("items").get(0);
        var second = secondPage.path("items").get(0);
        assertEquals("order-a", first.path("externalOrderId").asText());
        assertEquals("order-b", second.path("externalOrderId").asText());
        assertEquals(new BigDecimal(paid.path("amount").asText()),
                new BigDecimal(first.path("amount").asText()).add(new BigDecimal(second.path("amount").asText())));
        assertEquals(receipt.path("id"), first.path("importId"));
        assertEquals(1, first.path("sourceRow").asInt());
        assertTrue(secondPage.path("nextCursor").isNull());
        var source = get(200, "/commerce/imports/" + first.path("importId").asText(), admin);
        assertEquals(receipt.path("sha256"), source.path("sha256"));

        assertEquals(0,get(200,"/commerce/members",admin).path("total").asInt(),"Unbound source members are not CRM members");
        String customer = createCustomer(admin);
        String filter = "customerId=" + customer;
        assertEquals(0, get(200, "/commerce/orders?" + filter, admin).path("total").asInt());
        assertEquals(0, get(200, "/commerce/overview?" + filter, admin).path("orderCount").asInt());
        assertEquals(0, get(200, "/commerce/members?" + filter, admin).path("total").asInt());

        call(200, "PUT", "/customers/" + customer + "/membership", admin, Map.of("mallMemberId", "m-1", "version", 0));
        var importedMember = get(200, "/commerce/members?" + filter, admin).path("items").get(0);
        assertEquals("m-1", importedMember.path("externalMemberId").asText());
        assertEquals(customer,importedMember.path("customerId").asText());assertEquals("商城联调客户",importedMember.path("customerName").asText());
        assertEquals(1,get(200,"/commerce/members",admin).path("total").asInt());
        assertEquals(2, get(200, "/commerce/overview?" + filter, admin).path("orderCount").asInt());
        assertEquals(2, get(200, "/commerce/orders?" + filter, admin).path("total").asInt());

        call(200, "PUT", "/customers/" + customer + "/membership", admin, Map.of("mallMemberId", "not-imported", "version", 1));
        assertEquals(0, get(200, "/commerce/orders?" + filter, admin).path("total").asInt());
        assertEquals(0, get(200, "/commerce/members?" + filter, admin).path("total").asInt());
    }

    @Test void founderReadsOnlyCustomerBoundOrdersWithoutManagementPrivileges()throws Exception{
        String founder=user(company,"FOUNDER","ACTIVE",false);
        String customer=createCustomer(admin);
        call(200,"PUT","/customers/"+customer+"/membership",founder,Map.of("mallMemberId","founder-member","level","金卡","version",0));
        upload(200,admin,json.writeValueAsString(Map.of("members",List.of(member("founder-member")),"orders",List.of(order("founder-order","founder-member","PAID","CNY","1280",ORDERED,UPDATED)))));
        var page=get(200,"/commerce/orders?customerId="+customer,founder);
        assertEquals(1,page.path("total").asInt());assertEquals("founder-order",page.path("items").get(0).path("externalOrderId").asText());
        assertEquals(1,get(200,"/commerce/orders?customerId="+customer+"&externalOrderId=founder-order",founder).path("total").asInt());
        get(403,"/commerce/orders",founder);
        get(403,"/commerce/orders?externalMemberId=founder-member",founder);
        get(403,"/commerce/orders?customerId="+customer+"&externalMemberId=founder-member",founder);
        get(403,"/commerce/orders?customerId="+customer,employee);
        get(404,"/commerce/orders?customerId="+createCustomer(otherAdmin),founder);
        get(403,"/commerce/overview?customerId="+customer,founder);
        get(403,"/commerce/members?customerId="+customer,founder);
        get(403,"/commerce/orders/export?customerId="+customer,founder);
        upload(403,founder,"{}");
        String initialFounder=user(company,"FOUNDER","ACTIVE",true);
        get(403,"/commerce/orders?customerId="+customer,initialFounder);
    }

    @Test
    void identicalConcurrentUploadsReuseReceiptAndAudit() throws Exception {
        String data = file(order("repeat", null, "PAID", "CNY", "139.50", ORDERED, UPDATED));
        var firstAttempt = http.sendAsync(uploadRequest(admin, data), HttpResponse.BodyHandlers.ofString());
        var secondAttempt = http.sendAsync(uploadRequest(admin, data), HttpResponse.BodyHandlers.ofString());
        var first = decode(200, firstAttempt.get(20, TimeUnit.SECONDS));
        var second = decode(200, secondAttempt.get(20, TimeUnit.SECONDS));
        assertEquals(first.path("id"), second.path("id"));
        assertNotEquals(first.path("replayed"), second.path("replayed"));
        assertEquals(1, db.count("SELECT count(*) FROM commerce_imports WHERE company_id=?", company));
        assertEquals(1, db.count("SELECT count(*) FROM audit_records WHERE company_id=? AND type='COMMERCE_IMPORTED'", company));
        assertEquals(1, get(200, "/commerce/overview", admin).path("orderCount").asInt());
        var equivalent = upload(200, admin, "\n" + data);
        assertEquals(1, equivalent.path("orders").path("unchanged").asInt());
        assertEquals(1, get(200, "/commerce/overview", admin).path("orderCount").asInt());
    }

    @Test
    void newerSnapshotsApplyOldSnapshotsDoNotAndConflictsRollBack() throws Exception {
        upload(200, admin, file(order("revision", null, "PAID", "CNY", "15", ORDERED, UPDATED)));
        String newer = "2026-11-24T02:00:00+08:00";
        var fresh = upload(200, admin, file(order("revision", null, "REFUNDED", "CNY", "15", ORDERED, newer)));
        var old = upload(200, admin, file(order("revision", null, "PAID", "CNY", "15", ORDERED, ORDERED)));
        assertEquals(1, old.path("orders").path("stale").asInt());

        var outcome = upload(409, admin, json.writeValueAsString(Map.of(
                "members", List.of(member("new-member")), "orders", List.of(
                        order("new-order", "new-member", "PAID", "CNY", "1", ORDERED, UPDATED),
                        order("revision", null, "PAID", "CNY", "15", ORDERED, newer)))));
        assertEquals("COMMERCE_SNAPSHOT_CONFLICT", outcome.path("code").asText());
        assertEquals("orders", outcome.path("section").asText());
        assertEquals(2, outcome.path("row").asInt());
        assertEquals("sourceUpdatedAt", outcome.path("field").asText());
        assertEquals(0, get(200, "/commerce/members", admin).path("total").asInt());
        assertEquals(3, db.count("SELECT count(*) FROM commerce_imports WHERE company_id=?", company));

        var identityChange = upload(409, admin, file(order("revision", null, "REFUNDED", "USD", "15", ORDERED,
                "2026-11-24T03:00:00+08:00")));
        assertEquals("currency", identityChange.path("field").asText());
        var summary = get(200, "/commerce/overview", admin);
        assertEquals(1, summary.path("orderCount").asInt());
        assertEquals("REFUNDED", summary.path("groups").get(0).path("status").asText());
        assertEquals(fresh.path("id"), get(200, "/commerce/orders", admin).path("items").get(0).path("importId"));
    }

    @Test
    void rejectsForeignMemberAndInvalidFileWithLocationAndNoRows() throws Exception {
        upload(200, otherAdmin, json.writeValueAsString(Map.of("members", List.of(member("foreign-member")))));
        var missing = upload(400, admin, file(order("bad", "foreign-member", "PAID", "CNY", "1", ORDERED, UPDATED)));
        assertEquals("orders", missing.path("section").asText());
        assertEquals(1, missing.path("row").asInt());
        assertEquals("externalMemberId", missing.path("field").asText());
        assertFalse(missing.toString().contains("foreign-member"));
        assertFalse(missing.path("traceId").asText().isBlank());
        assertEquals(0, db.count("SELECT count(*) FROM commerce_imports WHERE company_id=?", company));

        assertEquals("file", upload(400, admin, "{}").path("section").asText());
        assertEquals("COMMERCE_FILE_TOO_LARGE", upload(413, admin, " ".repeat(1024 * 1024 + 1)).path("code").asText());
        assertEquals(0, get(200, "/commerce/orders", admin).path("total").asInt());
    }

    @Test
    void enforcesEveryCommerceEntryAndTenantScope() throws Exception {
        String data = file(order("same", null, "PAID", "CNY", "19.99", ORDERED, UPDATED));
        var imported = upload(200, admin, data);
        String batch = "/commerce/imports/" + imported.path("id").asText();
        for (var unauthorized : List.of(employee, pending, initialPassword)) {
            for (var path : List.of("/commerce/overview", "/commerce/orders", "/commerce/members", batch)) {
                get(403, path, unauthorized);
            }
            upload(403, unauthorized, data);
        }
        get(401, "/commerce/orders", null);
        get(404, batch, otherAdmin);
        assertEquals(0, get(200, "/commerce/overview", otherAdmin).path("orderCount").asInt());
        assertEquals(0, get(200, "/commerce/orders", otherAdmin).path("total").asInt());
        assertNotEquals(imported.path("id"), upload(200, otherAdmin, data).path("id"));
        assertEquals(1, get(200, "/commerce/overview", otherAdmin).path("orderCount").asInt());
        assertEquals(1, get(200, "/commerce/overview", admin).path("orderCount").asInt());

        String otherCustomer = createCustomer(otherAdmin);
        for (var path : List.of("/commerce/orders", "/commerce/overview", "/commerce/members")) {
            get(404, path + "?customerId=" + otherCustomer, admin);
            get(400, path + "?customerId=one&externalMemberId=two", admin);
        }
        get(400, "/commerce/overview?from=bad-date", admin);
        get(400, "/commerce/overview?from=2026-11-25&to=2026-11-24", admin);
        get(400, "/commerce/orders?status=BOGUS", admin);
        get(400, "/commerce/orders?limit=0", admin);

        db.update("UPDATE users SET role='EMPLOYEE' WHERE id=(SELECT user_id FROM sessions WHERE token_hash=?)", Db.hash(admin));
        get(403, "/commerce/overview", admin);
        get(403, "/commerce/orders", admin);
    }

    private static final String HEADER=String.join(",",cn.workpanel.module.commerce.application.CommerceSpreadsheetService.HEADERS)+"\n";
    private String sheetRow(String order,String ref,String amount){
        return order+","+ref+",已支付,CNY,"+amount+","+ORDERED+",\n";
    }
    @Test void spreadsheetPreviewIsReadOnlyAndConfirmRechecksScopeAndProblems() throws Exception {
        get(403,"/commerce/imports/template",admin);
        String customer=createCustomer(admin);
        call(200,"PUT","/customers/"+customer+"/membership",admin,Map.of("mallMemberId","ref","version",0));
        db.update("UPDATE users SET account=? WHERE id=?",SOURCE_ACCOUNT,userId(admin));
        try {
        for(String format:List.of("xlsx","csv")){
            var template=http.send(request("/commerce/imports/template?format="+format,admin).GET().build(),HttpResponse.BodyHandlers.ofByteArray());
            assertEquals(200,template.statusCode());
            assertTrue(template.headers().firstValue("Content-Disposition").orElse("").contains("."+format));
            assertEquals(HEADER.strip(),String.join(",",cn.workpanel.shared.application.SpreadsheetFiles.read("template."+format,template.body()).getFirst()));
        }
        get(403,"/commerce/imports/orders/template",employee);
        previewOrders(400,admin,"单号,人\n1,甲");
        String csv=HEADER+sheetRow("new","ref","30")+sheetRow("next",customer,"12.50")
            +sheetRow("other","missing","12")+sheetRow("","ref","10")+sheetRow("bad","ref","-1");
        var preview=previewSheet(200,admin,csv,"sheets");
        assertEquals(2,preview.at("/summary/validRows").asInt(),preview.toString());
        assertEquals(3,preview.at("/summary/skippedRows").asInt());
        assertEquals(1,preview.at("/summary/affectedCustomers").asInt());
        assertEquals("42.50",preview.at("/customerAccumulations/0/addedAmount").asText());
        assertEquals("CUSTOMER_NOT_FOUND",preview.at("/skippedDetails/0/category").asText());
        assertEquals("externalOrderId",preview.at("/skippedDetails/1/field").asText());
        assertEquals("amount",preview.at("/skippedDetails/2/field").asText());
        assertEquals(0,get(200,"/commerce/orders?externalOrderId=new",admin).path("total").asInt());
        String id=preview.path("id").asText();
        String export="/commerce/imports/sheets/"+id+"/skipped-export?format=csv";
        get(403,export,employee);
        var file=http.send(request(export,admin).GET().build(),HttpResponse.BodyHandlers.ofByteArray());
        assertEquals(200,file.statusCode());assertEquals(4,cn.workpanel.shared.application.SpreadsheetFiles.read("errors.csv",file.body()).size());
        confirmOrders(403,id,otherAdmin,true,"foreign-company");
        confirmOrders(403,id,user(company,"ADMIN","ACTIVE",false),true,"foreign-actor");
        confirmOrders(400,id,admin,false,"reject-problems");
        var receipt=confirmOrders(200,id,admin,true,"skip-problems");
        assertEquals(2,receipt.path("applied").asInt());
        assertEquals(3,receipt.path("skipped").asInt());
        assertEquals(receipt,confirmOrders(200,id,admin,true,"skip-problems"));
        assertEquals(2,previewOrders(200,admin,csv).path("unchanged").asInt());
        assertEquals(2,db.count("SELECT count(*) FROM member_value_entries WHERE company_id=? AND commerce_import_id=?",company,receipt.path("importId").asText()));
        assertEquals(1,previewOrders(200,admin,HEADER+sheetRow("new","ref","33")).path("conflict").asInt());
        String expired=previewOrders(200,admin,csv).path("id").asText();
        db.update("UPDATE commerce_import_previews SET created_at=now()-interval '2 hours', expires_at=now()-interval '1 hour' WHERE id=?",expired);
        previewOrders(200,admin,csv);
        assertTrue(confirmOrders(409,expired,admin,true,"expired").toString().contains("IMPORT_EXPIRED"));
        previewOrders(413,admin,HEADER+"x".repeat(5*1024*1024));
        } finally {db.update("UPDATE users SET account=id WHERE id=?",userId(admin));}
    }

    @Test void sheetResolvesPriorityWithoutBindingVisitorsOrAmbiguousNames()throws Exception{
        String a=createCustomer(admin),b=createCustomer(admin),c=createCustomer(admin),foreign=createCustomer(otherAdmin);
        String phone="13600001234";
        db.update("UPDATE customers SET phone=?,name='唯一姓名' WHERE id=?",phone,c);
        call(200,"PUT","/customers/"+a+"/membership",admin,Map.of("mallMemberId",b,"version",0));
        db.update("UPDATE users SET account=? WHERE id=?",SOURCE_ACCOUNT,userId(admin));
        try{
            String bad=HEADER+sheetRow("visitor","","1")+sheetRow("dup","商城联调客户","1")
                +sheetRow("foreign",foreign,"1")+sheetRow("usd",a,"1").replace("CNY","USD");
            var invalid=previewOrders(200,admin,bad);
            assertEquals("AMBIGUOUS_CUSTOMER",invalid.at("/skippedDetails/1/category").asText());
            assertEquals(4,invalid.path("skipped").asInt());
            confirmOrders(400,invalid.path("id").asText(),admin,true,"no-valid");
            String csv=HEADER+sheetRow("one",b,"2")+sheetRow("two",c,"3")+sheetRow("three",phone,"4")+sheetRow("four","唯一姓名","5");
            var report=previewOrders(200,admin,csv);
            assertEquals(a,report.at("/rows/0/customerId").asText());
            for(int i=1;i<4;i++)assertEquals(c,report.at("/rows/"+i+"/customerId").asText());
            db.update("UPDATE customers SET name='唯一姓名' WHERE id=?",b);
            var result=confirmOrders(200,report.path("id").asText(),admin,true,"recheck");
            assertEquals(3,result.path("applied").asInt());
            assertEquals(1,db.count("SELECT count(*) FROM customer_memberships WHERE company_id=?",company));
        }finally{db.update("UPDATE users SET account=id WHERE id=?",userId(admin));}
    }

    @Test void feedbackCanExceedQuotaButDoesNotDoubleCharge()throws Exception{
        String root="/commerce/member-value-audit/accounts/",a=createCustomer(admin),b=createCustomer(admin),foreign=createCustomer(otherAdmin);
        String path=root+a+"/activities";
        var body=Map.of("title","服务反馈","amount","12.00","businessAt",ORDERED);
        db.update("UPDATE users SET account=? WHERE id=?",SOURCE_ACCOUNT,userId(admin));
        try{
            decode(409,http.send(jsonCommand(root+b+"/activities",admin,body,"unbooked"),HttpResponse.BodyHandlers.ofString()));
            decode(404,http.send(jsonCommand(root+foreign+"/activities",admin,body,"foreign"),HttpResponse.BodyHandlers.ofString()));
            decode(403,http.send(jsonCommand(path,employee,body,"forbidden"),HttpResponse.BodyHandlers.ofString()));
            get(404,root+foreign+"/detail",admin);
            var p=previewOrders(200,admin,HEADER+sheetRow("000000000000000000012345",a,"10"));
            confirmOrders(200,p.path("id").asText(),admin,true,"credit");
            for(String amount:List.of("0","-1","1.001"))
                decode(400,http.send(jsonCommand(path,admin,Map.of("title","异常","amount",amount,"businessAt",ORDERED),"bad"),HttpResponse.BodyHandlers.ofString()));
            var cmd=jsonCommand(path,admin,body,"feedback");
            var saved=decode(201,http.send(cmd,HttpResponse.BodyHandlers.ofString()));
            assertEquals(saved,decode(201,http.send(cmd,HttpResponse.BodyHandlers.ofString())));
            decode(201,http.send(jsonCommand(path,admin,body,"again"),HttpResponse.BodyHandlers.ofString()));
            var detail=get(200,root+a+"/detail?limit=1",admin);
            assertEquals("-14.00",detail.at("/ledger/balance").asText());
            assertEquals("0.00",detail.at("/ledger/remaining").asText());
            assertEquals(2,detail.path("totalActivities").asInt());
            assertEquals(1,detail.path("nextCursor").asInt());
        }finally{db.update("UPDATE users SET account=id WHERE id=?",userId(admin));}
    }

    private JsonNode previewOrders(int status,String token,String csv)throws Exception{
        return previewSheet(status,token,csv,"orders");
    }

    @Test void memberSourcePreviewRequiresDesignatedAdminAndNeverWritesBusinessRows() throws Exception {
        String root="/commerce/imports/member-orders";
        String header=String.join(",",cn.workpanel.module.commerce.domain.MemberOrderSheet.HEADERS);
        String row="1,同名,2026/1/2,,2000,1,0,000001,代收人,13912345678,合成私有地址,00002,,00003,会员,10000,10000,已完成,已支付,2026-1-2 9:00";
        String csv=header+"\n"+row+"\n"+row;
        for(String who:List.of(admin,employee,otherAdmin)){
            get(403,root+"/template",who);
            previewSheet(403,who,csv,"member-orders");
        }
        get(401,root+"/template",null);
        db.update("UPDATE users SET account=? WHERE id=(SELECT user_id FROM sessions WHERE token_hash=?)",SOURCE_ACCOUNT,Db.hash(admin));
        try {
            var template=http.send(request(root+"/template?format=csv",admin).GET().build(),HttpResponse.BodyHandlers.ofByteArray());
            assertEquals(200,template.statusCode());
            assertTrue(template.headers().firstValue("Cache-Control").orElse("").contains("no-store"));
            assertEquals(List.of(cn.workpanel.module.commerce.domain.MemberOrderSheet.HEADERS),
                cn.workpanel.shared.application.SpreadsheetFiles.read("source.csv",template.body()));
            for(int i=0;i<2;i++){
                var data=previewSheet(200,admin,csv,"member-orders");
                assertEquals(2,data.path("sourceRows").asInt());assertEquals(1,data.path("orders").size());
                assertEquals("000001",data.at("/orders/0/orderId").asText());
                assertEquals("10000.00",data.at("/orders/0/paidAmount").asText());
                assertEquals("2000.00",data.at("/orders/0/openingUsed").asText());
                assertTrue(data.at("/orders/0/issues").isEmpty());
                for(String sensitive:List.of("代收人","13912345678","合成私有地址","00003"))assertFalse(data.toString().contains(sensitive));
            }
            previewSheet(400,admin,"订单编号\n1","member-orders");
            for(String table:List.of("commerce_imports","commerce_members","commerce_orders","customers"))
                assertEquals(0,db.count("SELECT count(*) FROM "+table+" WHERE company_id=?",company),table);
        } finally {
            db.update("UPDATE users SET account='commerce-'||id WHERE account=?",SOURCE_ACCOUNT);
        }
    }

    private JsonNode previewSheet(int status,String token,String csv,String kind)throws Exception{
        String boundary="orders-"+Db.id();
        String body="--"+boundary+"\r\nContent-Disposition: form-data; name=\"file\"; filename=\"input.csv\"\r\nContent-Type: text/csv\r\n\r\n"+csv+"\r\n--"+boundary+"--\r\n";
        return decode(status,http.send(request("/commerce/imports/"+kind+"/preview",token).header("Content-Type","multipart/form-data; boundary="+boundary).POST(HttpRequest.BodyPublishers.ofString(body)).build(),HttpResponse.BodyHandlers.ofString()));
    }

    @Test void nonMemberParticipationRequiresCurrentServiceScopeEvenOnReplay() throws Exception {
        String customer=createCustomer(admin),employeeId=userId(employee),adminId=userId(admin);
        String endpoint="/customers/"+customer+"/participations";
        var draft=Map.of("kind","SALON","title","隔离验收","businessDate","2026-12-07",
            "ownerId",employeeId,"participants",List.of());
        var command=jsonCommand(endpoint,employee,Map.of("participation",draft),"service-only");
        db.update("""
            INSERT INTO customer_entry_grants(company_id,customer_id,recipient_id,resource,granted_by)
            VALUES (?,?,?,'field:name',?)
            """,company,customer,employeeId,adminId);
        decode(403,http.send(command,HttpResponse.BodyHandlers.ofString()));
        db.update("""
            INSERT INTO customer_entry_grants(company_id,customer_id,recipient_id,resource,granted_by)
            VALUES (?,?,?,'field:contacts',?)
            """,company,customer,employeeId,adminId);
        var receipt=decode(201,http.send(command,HttpResponse.BodyHandlers.ofString()));
        assertFalse(receipt.path("id").asText().isBlank());
        assertFalse(receipt.has("transactionId"));
        assertEquals(receipt,decode(201,http.send(command,HttpResponse.BodyHandlers.ofString())));
        assertEquals(1,db.count("SELECT count(*) FROM offline_deliveries WHERE company_id=? AND customer_id=?",company,customer));
        assertEquals(0,db.count("SELECT count(*) FROM member_value_entries WHERE company_id=? AND customer_id=?",company,customer));
        db.update("DELETE FROM customer_entry_grants WHERE company_id=? AND customer_id=? AND recipient_id=? AND resource='field:contacts'",
            company,customer,employeeId);
        decode(403,http.send(command,HttpResponse.BodyHandlers.ofString()));
    }
    @Test void memberAmountDirectoryIncludesLegacyMembershipWithoutInventingBalances() throws Exception {
        String path="/commerce/member-value-audit/accounts",first=createCustomer(admin),legacy=createCustomer(admin),foreign=createCustomer(otherAdmin);
        createCustomer(admin); // Non-members must not appear.
        call(200,"PUT","/customers/"+first+"/membership",admin,Map.of("mallMemberId","amount-first","version",0));
        call(200,"PUT","/customers/"+legacy+"/membership",admin,Map.of("mallMemberId","legacy-100%","version",0));
        call(200,"PUT","/customers/"+foreign+"/membership",otherAdmin,Map.of("mallMemberId","foreign-only","version",0));
        get(403,path,admin);get(403,path,employee);get(403,path,otherAdmin);get(403,path,initialPassword);
        String adminId=userId(admin);db.update("UPDATE users SET account=? WHERE id=?",SOURCE_ACCOUNT,adminId);
        try {
            String csv=String.join(",",cn.workpanel.module.commerce.domain.MemberOrderSheet.HEADERS)
                +"\n1,合成客户,2020/1/1,,20.05,0,0,001,,,,,,,会员,100.10,100.10,已完成,已支付,2020/1/1";
            importValue(200,admin,"/commerce/member-value/"+first,csv,Map.of("completeHistory",true,"cutoffNote","完整历史","orders",List.of(Map.of("orderNo","001","memberProduct",true,"memberPaid","100.10"))),"amount-directory");
            get(400,path,admin);
            var page=get(200,path+"?search=-&limit=1",admin);var next=get(200,path+"?search=-&limit=1&cursor=1",admin);
            assertEquals(2,page.path("total").asInt());assertEquals("1",page.path("nextCursor").asText());assertTrue(next.path("nextCursor").isNull());
            assertNotEquals(page.at("/items/0/customerId"),next.at("/items/0/customerId"));
            var funded=get(200,path+"?search=amount-first",admin).at("/items/0");
            assertTrue(funded.path("hasLedger").asBoolean());assertEquals("100.10",funded.path("total").asText());assertEquals("20.05",funded.path("used").asText());assertEquals("80.05",funded.path("balance").asText());
            var unbooked=get(200,path+"?search=legacy-100%25",admin).at("/items/0");
            assertFalse(unbooked.path("hasLedger").asBoolean());for(String field:List.of("total","used","balance"))assertTrue(unbooked.path(field).isNull(),field);
            assertEquals(1,get(200,path+"?search="+first,admin).path("total").asInt());
            assertEquals(0,get(200,path+"?search=foreign-only",admin).path("total").asInt());
            assertEquals(0,get(200,path+"?search=missing",admin).path("items").size());
            get(400,path+"?limit=0",admin);get(400,path+"?cursor=-1",admin);get(400,path+"?search="+"a".repeat(101),admin);
            assertEquals("no-store",http.send(request(path+"?search=amount",admin).GET().build(),HttpResponse.BodyHandlers.ofString()).headers().firstValue("Cache-Control").orElseThrow());
            db.update("UPDATE users SET role='EMPLOYEE' WHERE id=?",adminId);get(403,path,admin);
        } finally {db.update("UPDATE users SET account=id,role='ADMIN' WHERE id=?",adminId);}
    }

    @Test void participationAndDebitCommitTogetherAndReplayDoesNotChargeTwice() throws Exception {
        String customer=createCustomer(admin),root="/commerce/member-value/"+customer;
        String adminId=userId(admin),employeeId=userId(employee),window=Db.id();
        db.update("UPDATE users SET account=? WHERE id=?",SOURCE_ACCOUNT,adminId);
        try {
            String csv=String.join(",",cn.workpanel.module.commerce.domain.MemberOrderSheet.HEADERS)
                +"\n1,联合登记客户,2020/1/1,,20,0,0,JOINT-001,,,,,,,会员,100,100,已完成,已支付,2020/1/1";
            var confirmation=Map.of("completeHistory",true,"cutoffNote","合成完整历史","orders",
                List.of(Map.of("orderNo","JOINT-001","memberProduct",true,"memberPaid","100.00")));
            importValue(200,admin,root,csv,confirmation,"joint-init");
            db.update("""
                INSERT INTO customer_share_windows(id,company_id,customer_id,recipient_id,granted_by,reason,starts_at)
                VALUES (?,?,?,?,?,'联合登记测试',now()-interval '1 day')
                """,window,company,customer,employeeId,adminId);
            for(String resource:List.of("field:contacts","collection:memberDebit"))
                db.update("INSERT INTO customer_share_items(window_id,resource) VALUES (?,?)",window,resource);
            var participation=Map.of("kind","SALON","title","合成参与","businessDate","2026-12-10",
                "ownerId",employeeId,"participants",List.of());
            var debit=new java.util.HashMap<String,Object>(Map.of("amount","81.00","businessAt",ORDERED,
                "type","SERVICE","content","参与服务","quantity",1,"reason","确认兑现"));
            String path="/customers/"+customer+"/participations";
            decode(409,http.send(jsonCommand(path,employee,Map.of("participation",participation,"debit",debit),"joint"),HttpResponse.BodyHandlers.ofString()));
            assertEquals(0,db.count("SELECT count(*) FROM offline_deliveries WHERE company_id=? AND customer_id=?",company,customer));
            assertEquals("80.00",get(200,root,admin).path("balance").asText());
            debit.put("amount","12.50");
            var command=jsonCommand(path,employee,Map.of("participation",participation,"debit",debit),"joint");
            var receipt=decode(201,http.send(command,HttpResponse.BodyHandlers.ofString()));
            assertFalse(receipt.path("transactionId").asText().isBlank());
            assertEquals("67.50",receipt.path("balance").asText());
            assertEquals(receipt,decode(201,http.send(command,HttpResponse.BodyHandlers.ofString())));
            assertEquals(1,db.count("SELECT count(*) FROM offline_deliveries WHERE company_id=? AND customer_id=?",company,customer));
            assertEquals(1,db.count("SELECT count(*) FROM member_delivery_debits WHERE company_id=? AND customer_id=?",company,customer));
            String founder=user(company,"FOUNDER","ACTIVE",false),reviewer=user(company,"EMPLOYEE","ACTIVE",false);
            String reviewerId=userId(reviewer);
            db.update("INSERT INTO customer_entry_grants(company_id,customer_id,recipient_id,resource,granted_by) VALUES (?,?,?,'field:contacts',?)",company,customer,reviewerId,userId(founder));
            var teamBody=Map.<String,Object>of("leadId",reviewerId,"founderId",userId(founder),"version",0,"reason","C09独立审核人");
            decode(200,http.send(request("/customers/"+customer+"/service-team",founder)
                .header("Content-Type","application/json").header("Idempotency-Key","c09-team")
                .PUT(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(teamBody))).build(),HttpResponse.BodyHandlers.ofString()));
            String delivery=receipt.path("id").asText();
            var edit=decode(202,http.send(jsonCommand("/customers/"+customer+"/change-requests",employee,Map.of("changeType","PARTICIPATION_UPDATE","deliveryId",delivery,"expectedVersion",1,"reason","C09修改参与正文","changes",Map.of("title","C09批准后正文")),"c09-edit"),HttpResponse.BodyHandlers.ofString()));
            String review="/reviews/"+edit.path("reviewId").asText();
            assertEquals("合成参与",get(200,"/offline-deliveries/"+delivery,employee).path("title").asText());
            call(403,"POST",review+"/decision",employee,Map.of("approve",true,"expectedVersion",1));
            call(200,"POST",review+"/decision",reviewer,Map.of("approve",true,"expectedVersion",1));
            assertEquals("C09批准后正文",get(200,"/offline-deliveries/"+delivery,employee).path("title").asText());
            assertEquals("67.50",get(200,root,admin).path("balance").asText());
            assertEquals(1,db.count("SELECT count(*) FROM member_delivery_debits WHERE company_id=? AND customer_id=?",company,customer));
            db.update("UPDATE customer_share_windows SET ends_at=now()-interval '1 minute' WHERE id=?",window);
            decode(403,http.send(command,HttpResponse.BodyHandlers.ofString()));
            assertEquals("67.50",get(200,root,admin).path("balance").asText());
        } finally { db.update("UPDATE users SET account='commerce-'||id WHERE id=?",adminId); }
    }
    @Test void memberValueIsTenantScopedConservesMoneyAndRechecksGrantsOnReplay()throws Exception{
        String customer=createCustomer(admin),root="/commerce/member-value/"+customer;
        String csv=String.join(",",cn.workpanel.module.commerce.domain.MemberOrderSheet.HEADERS)
            +"\n1,合成客户,2020/1/1,,2000,0,0,001,,,,,,,会员,10000,10000,已完成,已支付,2020/1/1";
        var confirm=Map.of("completeHistory",true,"cutoffNote","隔离测试历史完整","orders",
            List.of(Map.of("orderNo","001","memberProduct",true,"memberPaid","10000.00")));
        var debit=Map.of("amount","500.00","businessAt",ORDERED,"type","SERVICE","content","合成服务","quantity",1,"reason","兑现服务");
        importValue(403,admin,root,csv,confirm,"unauthorized");
        String adminId=userId(admin),employeeId=userId(employee);
        db.update("UPDATE users SET account=? WHERE id=?",SOURCE_ACCOUNT,adminId);
        try{
            importValue(409,admin,root,csv.replace(",,2000,",",,12000,"),confirm,"incomplete");
            assertEquals(0,db.count("SELECT count(*) FROM member_value_entries WHERE company_id=?",company));
            var first=importValue(200,admin,root,csv,confirm,"init");
            assertEquals("8000.00",first.path("balance").asText());
            assertEquals("2020-01-01",first.path("expiresOn").asText());
            assertEquals(first,importValue(200,admin,root,csv,confirm,"init"));
            assertEquals(0,importValue(200,admin,root,csv,confirm,"new-key").path("applied").asInt());
            assertEquals(0,importValue(200,admin,root,csv+"\n",confirm,"new-file").path("applied").asInt());
            importValue(409,admin,root,csv.replace("已完成","已支付"),confirm,"changed");
            importValue(409,admin,"/commerce/member-value/"+createCustomer(admin),csv,confirm,"other-customer");
            get(403,root,employee);get(403,root,otherAdmin);
            String window=Db.id();
            db.update("""
                INSERT INTO customer_share_windows(id,company_id,customer_id,recipient_id,granted_by,reason,starts_at)
                VALUES (?,?,?,?,?,'合成测试',now()-interval '2 days')
                """,window,company,customer,employeeId,adminId);
            db.update("INSERT INTO customer_share_items(window_id,resource) VALUES (?,'collection:memberSummary')",window);
            var detail=get(200,"/customers/"+customer,employee);
            assertEquals("8000.00",detail.at("/memberValue/balance").asText());
            assertFalse(detail.at("/memberValue/canDebit").asBoolean(true));
            assertFalse(detail.path("canAppendProgress").asBoolean(true));
            get(403,root+"/entries",employee);
            decode(403,http.send(jsonCommand(root+"/debits",employee,debit,"spend"),HttpResponse.BodyHandlers.ofString()));
            db.update("INSERT INTO customer_share_items(window_id,resource) VALUES (?,'collection:memberDebit')",window);
            assertTrue(get(200,"/customers/"+customer,employee).at("/memberValue/canDebit").asBoolean());
            var order=jsonCommand(root+"/debits",employee,debit,"spend");
            var paid=decode(200,http.send(order,HttpResponse.BodyHandlers.ofString()));
            assertEquals("7500.00",paid.path("balance").asText());
            assertEquals(paid,decode(200,http.send(order,HttpResponse.BodyHandlers.ofString())));
            String reversal=root+"/debits/"+paid.path("id").asText()+"/reversal";
            decode(403,http.send(jsonCommand(reversal,employee,Map.of("reason","合成冲正"),"bad"),HttpResponse.BodyHandlers.ofString()));
            var high=new java.util.HashMap<>(debit);high.put("amount","7000");
            var t1=http.sendAsync(jsonCommand(root+"/debits",employee,high,"concurrent-a"),HttpResponse.BodyHandlers.ofString());
            var t2=http.sendAsync(jsonCommand(root+"/debits",employee,high,"concurrent-b"),HttpResponse.BodyHandlers.ofString());
            assertEquals(List.of(200,409),java.util.stream.Stream.of(t1.get().statusCode(),t2.get().statusCode()).sorted().toList());
            assertEquals("500.00",get(200,root,admin).path("balance").asText());
            var reversed=decode(200,http.send(jsonCommand(reversal,admin,Map.of("reason","合成冲正"),"reverse"),HttpResponse.BodyHandlers.ofString()));
            assertEquals("1000.00",reversed.path("balance").asText());
            decode(409,http.send(jsonCommand(reversal,admin,Map.of("reason","重复"),"twice"),HttpResponse.BodyHandlers.ofString()));
            assertEquals(5,get(200,root+"/entries",admin).size());
            String audit="/commerce/member-value-audit";
            var account=get(200,audit+"/accounts?search="+customer,admin).at("/items/0");
            assertEquals("10000.00",account.path("total").asText());assertEquals("9000.00",account.path("used").asText());assertEquals("1000.00",account.path("balance").asText());

            assertEquals(2,get(200,audit+"?kind=DEBIT&actorId="+employeeId+"&customerId="+customer,admin).size());
            assertEquals(0,get(200,audit+"?from=2040-01-01",admin).size());
            get(400,audit+"?from=2040-01-01&to=2030-01-01",admin);
            get(403,audit,employee);get(403,audit+"/export",employee);
            var csvAudit=http.send(request(audit+"/export?kind=REVERSAL&format=csv",admin).GET().build(),HttpResponse.BodyHandlers.ofString());
            assertEquals(200,csvAudit.statusCode());assertEquals(2,csvAudit.body().lines().count());
            assertTrue(csvAudit.body().contains("合成冲正"));
            assertEquals(9000,db.count("SELECT sum(amount)::bigint FROM member_value_allocations WHERE company_id=?",company));
            db.update("DELETE FROM customer_share_items WHERE window_id=?",window);
            db.update("INSERT INTO customer_share_items(window_id,resource) VALUES (?,'collection:memberHistory')",window);
            var historyOnly=get(200,"/customers/"+customer,employee);
            assertTrue(historyOnly.path("canReadMemberHistory").asBoolean());
            assertFalse(historyOnly.has("memberValue"));
            var entries=get(200,root+"/entries",employee);
            assertEquals(5,entries.size());assertFalse(entries.get(0).has("balanceAfter"));
            get(403,root,employee);
            db.update("UPDATE customer_share_windows SET ends_at=now()-interval '1 minute' WHERE id=?",window);
            get(403,root+"/entries",employee);
            decode(403,http.send(order,HttpResponse.BodyHandlers.ofString()));get(403,root,employee);
            assertEquals("1000.00",get(200,root,admin).path("balance").asText());
        }finally{db.update("UPDATE users SET account='commerce-'||id WHERE id=?",adminId);}
    }
    @Test void c04c05ExactAcceptanceAmountsRejectInvalidDebitsAndReverseOnlyOnce() throws Exception {
        String customer=createCustomer(admin),root="/commerce/member-value/"+customer;
        String adminId=userId(admin),employeeId=userId(employee),window=Db.id();
        db.update("UPDATE users SET account=? WHERE id=?",SOURCE_ACCOUNT,adminId);
        try {
            String csv=String.join(",",cn.workpanel.module.commerce.domain.MemberOrderSheet.HEADERS)
                +"\n1,C样本,2020/1/1,,20,0,0,C-60,,,,,,,会员,60,60,已完成,已支付,2020/1/1"
                +"\n1,C样本,2020/1/1,,20,0,0,C-40,,,,,,,会员,40,40,已完成,已支付,2020/1/1";
            var confirm=Map.of("completeHistory",true,"cutoffNote","C04/C05隔离合成历史","orders",List.of(
                Map.of("orderNo","C-60","memberProduct",true,"memberPaid","60.00"),Map.of("orderNo","C-40","memberProduct",true,"memberPaid","40.00")));
            assertEquals("80.00",importValue(200,admin,root,csv,confirm,"c-opening").path("balance").asText());
            db.update("INSERT INTO customer_share_windows(id,company_id,customer_id,recipient_id,granted_by,reason,starts_at) VALUES (?,?,?,?,?,'C验收',now()-interval '1 minute')",window,company,customer,employeeId,adminId);
            db.update("INSERT INTO customer_share_items(window_id,resource) VALUES (?,'collection:memberSummary')",window);
            assertFalse(get(200,"/customers/"+customer,employee).at("/memberValue/canDebit").asBoolean(true));
            var debit=new java.util.HashMap<String,Object>(Map.of("amount","12.50","businessAt",ORDERED,"type","SERVICE","content","C合成服务","quantity",1,"reason","测试兑现"));
            decode(403,http.send(jsonCommand(root+"/debits",employee,debit,"c-no-grant"),HttpResponse.BodyHandlers.ofString()));
            db.update("INSERT INTO customer_share_items(window_id,resource) VALUES (?,'collection:memberDebit')",window);
            assertTrue(get(200,"/customers/"+customer,employee).at("/memberValue/canDebit").asBoolean());
            for(String amount:List.of("0","1.001","80.01")) {
                debit.put("amount",amount);
                decode(amount.equals("80.01")?409:400,http.send(jsonCommand(root+"/debits",employee,debit,"c-invalid-"+amount),HttpResponse.BodyHandlers.ofString()));
                var unchanged=get(200,root,admin);assertEquals("80.00",unchanged.path("balance").asText());assertEquals("20.00",unchanged.path("used").asText());
                assertEquals(0,db.count("SELECT count(*) FROM member_value_entries WHERE company_id=? AND customer_id=? AND kind='DEBIT'",company,customer));
            }
            debit.put("amount","12.50");var request=jsonCommand(root+"/debits",employee,debit,"c-single-click");
            var one=http.sendAsync(request,HttpResponse.BodyHandlers.ofString());var two=http.sendAsync(request,HttpResponse.BodyHandlers.ofString());
            var receipt=decode(200,one.get());assertEquals(receipt,decode(200,two.get()));assertEquals("67.50",receipt.path("balance").asText());
            var account=get(200,root,employee);assertEquals("100.00",account.path("total").asText());assertEquals("32.50",account.path("used").asText());
            assertEquals(1,db.count("SELECT count(*) FROM member_value_entries WHERE company_id=? AND customer_id=? AND kind='DEBIT'",company,customer));
            String reversal=root+"/debits/"+receipt.path("id").asText()+"/reversal";
            decode(400,http.send(jsonCommand(reversal,admin,Map.of("reason",""),"c-reverse-empty"),HttpResponse.BodyHandlers.ofString()));
            assertEquals("80.00",decode(200,http.send(jsonCommand(reversal,admin,Map.of("reason","测试纠错"),"c-reverse"),HttpResponse.BodyHandlers.ofString())).path("balance").asText());
            decode(409,http.send(jsonCommand(reversal,admin,Map.of("reason","不能重复冲正"),"c-reverse-again"),HttpResponse.BodyHandlers.ofString()));
            assertEquals("20.00",get(200,root,employee).path("used").asText());
            String nonMember=createCustomer(admin),nonMemberRoot="/commerce/member-value/"+nonMember,nonMemberWindow=Db.id();
            db.update("INSERT INTO customer_share_windows(id,company_id,customer_id,recipient_id,granted_by,reason,starts_at) VALUES (?,?,?,?,?,'C04非会员',now()-interval '1 minute')",nonMemberWindow,company,nonMember,employeeId,adminId);
            db.update("INSERT INTO customer_share_items(window_id,resource) VALUES (?,'collection:memberDebit')",nonMemberWindow);
            var noAccount=new java.util.HashMap<String,Object>(debit);noAccount.put("amount","1.00");
            decode(404,http.send(jsonCommand(nonMemberRoot+"/debits",employee,noAccount,"c-non-member"),HttpResponse.BodyHandlers.ofString()));
            assertEquals(0,db.count("SELECT count(*) FROM member_value_accounts WHERE company_id=? AND customer_id=?",company,nonMember));
            assertEquals(0,db.count("SELECT count(*) FROM member_value_entries WHERE company_id=? AND customer_id=?",company,nonMember));
        } finally {db.update("UPDATE users SET account='commerce-'||id WHERE id=?",adminId);}
    }

    @Test void memberOpeningAllocatesOldestCreditFirstAndLaterBatchOnlyAddsNewCredit() throws Exception {
        String customer=createCustomer(admin),root="/commerce/member-value/"+customer,adminId=userId(admin);
        String header=String.join(",",cn.workpanel.module.commerce.domain.MemberOrderSheet.HEADERS);
        String early="\n1,合成客户,2020/1/1,,60,0,0,010,,,,,,,会员,40,40,已完成,已支付,2020/1/1";
        String later="\n2,合成客户,2020/1/1,,60,0,0,020,,,,,,,会员,70,70,已完成,已支付,2020/1/2";
        var a=Map.of("orderNo","010","memberProduct",true,"memberPaid","40");
        var b=Map.of("orderNo","020","memberProduct",true,"memberPaid","70");
        db.update("UPDATE users SET account=? WHERE id=?",SOURCE_ACCOUNT,adminId);
        try {
            var opening=importValue(200,admin,root,header+later+early,Map.of("completeHistory",true,"cutoffNote","初始完整历史","orders",List.of(b,a)),"opening");
            assertEquals("50.00",opening.path("balance").asText());
            var allocations=db.rows("""
                SELECT credit.order_no,p.amount::text AS amount FROM member_value_allocations p
                JOIN member_value_entries credit ON credit.id=p.credit_id
                WHERE p.customer_id=? ORDER BY credit.order_no
                """,customer);
            assertEquals(List.of(Map.of("order_no","010","amount","40.00"),Map.of("order_no","020","amount","20.00")),allocations);
            String next=later.replace(",020,",",030,").replace("2020/1/2","2020/1/3");
            var c=Map.of("orderNo","030","memberProduct",true,"memberPaid","70");
            var appended=importValue(200,admin,root,header+(early+next).replace(",,60,",",,65,"),
                Map.of("completeHistory",false,"cutoffNote","含重复历史与新增订单","orders",List.of(a,c)),"append");
            assertEquals(1,appended.path("applied").asInt());assertFalse(appended.path("openingCreated").asBoolean(true));
            assertEquals("65.00",appended.path("sourceUsed").asText());assertEquals("60.00",appended.path("used").asText());
            assertEquals("120.00",appended.path("balance").asText());
        } finally {db.update("UPDATE users SET account='commerce-'||id WHERE id=?",adminId);}
    }
    @Test void separateGroupsRequireCompleteOrdersAndAnAuditedSnapshotDecision() throws Exception {
        String first=createCustomer(admin),second=createCustomer(admin),root="/commerce/member-value/",adminId=userId(admin);
        String header=String.join(",",cn.workpanel.module.commerce.domain.MemberOrderSheet.HEADERS);
        String row="\n1,来源甲,2028/1/1,,2,0,0,010,,,仅甲地址,,,,会员,10,10,已完成,已支付,2020/1/1";
        String other=row.replace("来源甲","来源乙").replace(",010,",",030,").replace("仅甲地址","仅乙地址");
        String file=header+row+row.replace(",010,",",020,").replace(",,2,",",,3,")+other;
        var a=Map.of("orderNo","010","memberProduct",true,"memberPaid","10");
        var b=Map.of("orderNo","020","memberProduct",true,"memberPaid","10");
        var c=Map.of("orderNo","030","memberProduct",true,"memberPaid","10");
        var command=new java.util.HashMap<String,Object>(Map.of("completeHistory",true,"cutoffNote","合成原表","orders",List.of(a)));
        db.update("UPDATE users SET account=? WHERE id=?",SOURCE_ACCOUNT,adminId);
        try {
            importValue(400,admin,root+first,file,command,"incomplete-group");
            command.put("orders",List.of(a,b,c));importValue(400,admin,root+first,file,command,"mixed");
            command.put("orders",List.of(a,b));importValue(400,admin,root+first,file,command,"source-conflict");
            command.put("snapshot",Map.of("openingUsed","3","expiresOn","2028-01-01","reason"," "));
            importValue(400,admin,root+first,file,command,"missing-reason");
            command.put("snapshot",Map.of("openingUsed","3","expiresOn","2028-01-01","reason","已与来源凭据核实"));
            importValue(400,admin,root+first,file.replace("已支付","支付未知"),command,"not-payment-override");
            importValue(400,admin,root+first,file.replace(",030,",",010,"),command,"ambiguous-order");
            assertEquals(0,db.count("SELECT count(*) FROM member_value_entries WHERE company_id=?",company));
            var applied=importValue(200,admin,root+first,file,command,"selected");
            assertEquals("17.00",applied.path("balance").asText());
            assertEquals(applied,importValue(200,admin,root+first,file,command,"selected"));
            var evidence=db.one("SELECT source_rows::text AS rows,decisions->'snapshot'->>'reason' AS basis FROM member_value_sources WHERE customer_id=?",first);
            assertFalse(evidence.get("rows").toString().contains("仅乙地址"));assertEquals("已与来源凭据核实",evidence.get("basis"));
            command.remove("snapshot");command.put("orders",List.of(c));
            assertEquals("8.00",importValue(200,admin,root+second,file,command,"other-group").path("balance").asText());
        } finally {db.update("UPDATE users SET account='commerce-'||id WHERE id=?",adminId);}
    }
    private String userId(String token){return (String)db.one("SELECT user_id FROM sessions WHERE token_hash=?",Db.hash(token)).get("user_id");}
    @Test void externalUseNeedsLatestSourceUniqueEvidenceAndCurrentAmounts() throws Exception {
        String customer=createCustomer(admin),root="/commerce/member-value/"+customer,adminId=userId(admin);
        String file=String.join(",",cn.workpanel.module.commerce.domain.MemberOrderSheet.HEADERS)
            +"\n1,来源甲,2028/1/1,,2,0,0,010,,,,,,,会员,10,10,已完成,已支付,2020/1/1";
        var confirmation=Map.of("completeHistory",true,"cutoffNote","已核实","orders",
            List.of(Map.of("orderNo","010","memberProduct",true,"memberPaid","10")));
        var use=new java.util.HashMap<>(Map.of("expectedUsed","2","amount","2","evidenceRef","receipt-1",
            "reason","仅管理员可读的逐笔核对说明","businessAt",ORDERED));
        db.update("UPDATE users SET account=? WHERE id=?",SOURCE_ACCOUNT,adminId);
        try{
            String opening=importValue(200,admin,root,file,confirmation,"initial").path("sourceId").asText();
            postExternal(409,root,opening,admin,use,"no-opening");
            String older=importValue(200,admin,root,file.replace(",,2,",",,5,"),confirmation,"older").path("sourceId").asText();
            String latest=importValue(200,admin,root,file.replace(",,2,",",,7,"),confirmation,"latest").path("sourceId").asText();
            postExternal(409,root,older,admin,use,"old-source");
            postExternal(403,root,latest,employee,use,"role");
            postExternal(409,"/commerce/member-value/"+createCustomer(admin),latest,admin,use,"wrong-customer");
            use.put("amount","6");postExternal(409,root,latest,admin,use,"too-large");
            use.put("amount","2");use.put("evidenceRef"," ");postExternal(400,root,latest,admin,use,"blank");
            use.put("evidenceRef","receipt-1");
            var first=postExternal(200,root,latest,admin,use,"accepted");
            assertEquals("6.00",first.path("balance").asText());
            assertEquals(first,postExternal(200,root,latest,admin,use,"accepted"));
            use.put("evidenceRef","receipt-2");postExternal(409,root,latest,admin,use,"stale");
            use.put("evidenceRef","receipt-1");use.put("expectedUsed","4");postExternal(409,root,latest,admin,use,"reuse");
            use.put("evidenceRef","receipt-2");use.put("amount","3");
            assertEquals("3.00",postExternal(200,root,latest,admin,use,"second").path("balance").asText());
            assertEquals(2,db.count("SELECT count(*) FROM member_value_reconciliations WHERE customer_id=?",customer));
            assertEquals(4,get(200,root+"/entries",admin).size());
            assertFalse(get(200,root+"/entries",admin).toString().contains("仅管理员可读"));
            var audit=get(200,"/commerce/member-value-audit?customerId="+customer+"&kind=DEBIT",admin);
            assertEquals("receipt-2",audit.get(0).path("evidenceRef").asText());
            assertEquals(latest,audit.get(0).path("reconciliationSource").asText());
            assertEquals("仅管理员可读的逐笔核对说明",audit.get(0).path("reason").asText());
            assertEquals(7,db.count("SELECT sum(amount)::bigint FROM member_value_allocations WHERE customer_id=?",customer));
        }finally{db.update("UPDATE users SET account='commerce-'||id WHERE id=?",adminId);}
    }
    private JsonNode postExternal(int status,String root,String source,String token,Object body,String key)throws Exception{
        return decode(status,http.send(jsonCommand(root+"/imports/"+source+"/external-use",token,body,key),HttpResponse.BodyHandlers.ofString()));
    }
    private HttpRequest jsonCommand(String path,String token,Object body,String key)throws Exception{
        return request(path,token).header("Content-Type","application/json").header("Idempotency-Key",key)
            .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build();
    }
    private JsonNode importValue(int status,String token,String root,String csv,Object confirm,String key)throws Exception{
        String b="ledger-"+Db.id();
        String parts="--"+b+"\r\nContent-Disposition: form-data; name=\"file\"; filename=\"source.csv\"\r\nContent-Type: text/csv\r\n\r\n"+csv
            +"\r\n--"+b+"\r\nContent-Disposition: form-data; name=\"confirmation\"\r\nContent-Type: application/json\r\n\r\n"+json.writeValueAsString(confirm)+"\r\n--"+b+"--\r\n";
        return decode(status,http.send(request(root+"/imports",token).header("Idempotency-Key",key)
            .header("Content-Type","multipart/form-data; boundary="+b).POST(HttpRequest.BodyPublishers.ofString(parts)).build(),HttpResponse.BodyHandlers.ofString()));
    }

    private JsonNode confirmOrders(int status,String id,String token,boolean skip,String key)throws Exception{
        var req=request("/commerce/imports/orders/"+id+"/confirm",token).header("Content-Type","application/json").header("Idempotency-Key",key)
            .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(Map.of("skipInvalid",skip)))).build();
        return decode(status,http.send(req,HttpResponse.BodyHandlers.ofString()));
    }

    @Test
    void publishesCommerceOpenApi() throws Exception {
        var response = http.send(request("/openapi", null).GET().build(), HttpResponse.BodyHandlers.ofString());
        var openapi = decode(200, response);
        var paths = openapi.path("paths");
        assertEquals("#/components/schemas/MemberValueConfirmation", paths.path("/api/commerce/member-value/{customer}/imports")
            .at("/post/requestBody/content/multipart~1form-data/schema/properties/confirmation/$ref").asText());
        assertEquals("#/components/schemas/Confirmation", paths.path("/api/customers/imports/{id}/confirm")
            .at("/post/requestBody/content/application~1json/schema/$ref").asText());
        assertTrue(openapi.at("/components/schemas/Confirmation/properties").has("skipInvalid"));
        assertTrue(openapi.at("/components/schemas/MemberValueConfirmation/properties").has("orders"));
        assertEquals("#/components/schemas/MemberSourcePreview", paths.path("/api/commerce/imports/member-orders/preview")
            .at("/post/responses/200/content/application~1json/schema/$ref").asText());
        var imports = paths.path("/api/commerce/imports").path("post");
        assertTrue(imports.path("requestBody").path("content").has("multipart/form-data"));
        assertTrue(imports.path("responses").path("409").toString().contains("ImportFailure"));
        for (String path : List.of("/overview", "/orders", "/members", "/imports/{id}")) {
            var success = paths.path("/api/commerce" + path).path("get").path("responses").path("200");
            assertTrue(success.path("content").path("application/json").has("schema"), path);
        }
        Files.writeString(Path.of("target", "commerce-openapi.json"), response.body(), StandardCharsets.UTF_8);
    }

    private String tenant() {
        String id = Db.id();
        db.update("INSERT INTO companies(id,name) VALUES (?,?)", id, "商城集成测试");
        return id;
    }

    private String user(String tenant, String role, String status, boolean mustChange) {
        String id = Db.id();
        String token = Db.id();
        db.update("""
                INSERT INTO users(id,company_id,account,password_hash,name,phone,role,status,must_change_password)
                VALUES (?,?,?,'not-used-for-login','集成测试',?,?,?,?)
                """, id, tenant, "commerce-" + id, "test-" + id, role, status, mustChange);
        db.update("INSERT INTO sessions VALUES (?,?,now()+interval '1 hour')", Db.hash(token), id);
        return token;
    }

    private String createCustomer(String who) throws Exception {
        String tenant=who.equals(otherAdmin)?otherCompany:company;
        String founder=user(tenant,"FOUNDER","ACTIVE",false);
        return call(201, "POST", "/customers", founder, Map.of("kind", "INDIVIDUAL", "name", "商城联调客户"))
                .path("id").asText();
    }

    private JsonNode get(int status, String path, String token) throws Exception {
        return call(status, "GET", path, token, null);
    }

    private JsonNode call(int status, String method, String path, String token, Object body) throws Exception {
        var request = request(path, token);
        if (body != null) request.header("Content-Type", "application/json");
        return decode(status, http.send(request.method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build(), HttpResponse.BodyHandlers.ofString()));
    }

    private JsonNode upload(int status, String token, String body) throws Exception {
        return decode(status, http.send(uploadRequest(token, body), HttpResponse.BodyHandlers.ofString()));
    }

    private HttpRequest uploadRequest(String token, String body) {
        String boundary = "commerce-test-" + Db.id();
        String multipart = "--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"input.json\"\r\n"
                + "Content-Type: application/json\r\n\r\n" + body + "\r\n--" + boundary + "--\r\n";
        return request("/commerce/imports", token).header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofString(multipart)).build();
    }

    private HttpRequest.Builder request(String path, String token) {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api" + path))
                .timeout(Duration.ofSeconds(20));
        if (token != null) request.header("Authorization", "Bearer " + token);
        return request;
    }

    private JsonNode decode(int status, HttpResponse<String> response) throws Exception {
        assertEquals(status, response.statusCode(), response.request().uri() + " " + response.body());
        return json.readTree(response.body());
    }

    private String file(Map<String, Object> order) throws Exception {
        return json.writeValueAsString(Map.of("orders", List.of(order)));
    }

    private static Map<String, Object> member(String id) {
        return Map.of("externalMemberId", id, "status", "ACTIVE", "level", "金卡", "sourceUpdatedAt", UPDATED);
    }

    private static Map<String, Object> order(String id, String member, String status, String currency, String amount,
                                             String orderedAt, String updatedAt) {
        var fields = new java.util.LinkedHashMap<String, Object>();
        fields.put("externalOrderId", id);
        fields.put("externalMemberId", member);
        fields.put("status", status);
        fields.put("currency", currency);
        fields.put("amount", amount);
        fields.put("orderedAt", orderedAt);
        fields.put("sourceUpdatedAt", updatedAt);
        return fields;
    }
}
