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

        String customer = createCustomer(admin);
        String filter = "customerId=" + customer;
        assertEquals(0, get(200, "/commerce/orders?" + filter, admin).path("total").asInt());
        assertEquals(0, get(200, "/commerce/overview?" + filter, admin).path("orderCount").asInt());
        assertEquals(0, get(200, "/commerce/members?" + filter, admin).path("total").asInt());

        call(200, "PUT", "/customers/" + customer + "/membership", admin, Map.of("mallMemberId", "m-1", "version", 0));
        var importedMember = get(200, "/commerce/members?" + filter, admin).path("items").get(0);
        assertEquals("m-1", importedMember.path("externalMemberId").asText());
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

    @Test
    void spreadsheetPreviewIsReadOnlyAndConfirmRechecksScopeAndProblems() throws Exception {
        for(String format:List.of("xlsx","csv")){
            var template=http.send(request("/commerce/imports/orders/template?format="+format,admin).GET().build(),HttpResponse.BodyHandlers.ofByteArray());
            assertEquals(200,template.statusCode());
            assertTrue(template.headers().firstValue("Content-Disposition").orElse("").contains("."+format));
            assertTrue(template.body().length>0);
        }
        get(403,"/commerce/imports/orders/template",employee);
        for(String id:List.of("same","older","conflict"))
            upload(200,admin,file(order(id,null,"PAID","CNY","20",ORDERED,UPDATED)));
        String header="externalOrderId,externalMemberId,status,currency,amount,orderedAt,sourceUpdatedAt\n";
        String csv=header+
            "new,,已支付,CNY,30,2026-11-24 00:00:00,"+UPDATED+"\n"+
            "same,,PAID,CNY,20,"+ORDERED+","+UPDATED+"\n"+
            "older,,PAID,CNY,20,"+ORDERED+","+ORDERED+"\n"+
            "conflict,,PAID,CNY,21,"+ORDERED+","+UPDATED+"\n"+
            "bad,,PAID,CNY,-1,"+ORDERED+","+UPDATED+"\n";
        var preview=previewOrders(200,admin,csv);
        for(String state:List.of("ready","unchanged","stale","conflict","invalid"))assertEquals(1,preview.path(state).asInt(),preview.toString());
        assertEquals(0,get(200,"/commerce/orders?externalOrderId=new",admin).path("total").asInt());
        String id=preview.path("id").asText();
        confirmOrders(404,id,otherAdmin,true,"foreign-company");
        confirmOrders(404,id,user(company,"ADMIN","ACTIVE",false),true,"foreign-actor");
        confirmOrders(400,id,admin,false,"reject-problems");
        var receipt=confirmOrders(200,id,admin,true,"skip-problems");
        assertEquals(1,receipt.path("applied").asInt());
        assertEquals(2,receipt.path("skipped").asInt());
        assertEquals(receipt,confirmOrders(200,id,admin,true,"skip-problems"));
        var row=get(200,"/commerce/orders?importId="+receipt.path("importId").asText(),admin).path("items").get(0);
        assertEquals("new",row.path("externalOrderId").asText());
        assertEquals(2,row.path("sourceRow").asInt());
        String expired=previewOrders(200,admin,csv).path("id").asText();
        db.update("UPDATE commerce_import_previews SET created_at=now()-interval '2 hours', expires_at=now()-interval '1 hour' WHERE id=?",expired);
        previewOrders(200,admin,csv);
        assertTrue(confirmOrders(409,expired,admin,true,"expired").toString().contains("IMPORT_EXPIRED"));
        previewOrders(413,admin,header+"x".repeat(1024*1024));
    }

    @Test
    void sheetReferenceLinksOrdersButDoesNotGrantMembershipAndCanBePromoted() throws Exception {
        String header="externalOrderId,externalMemberId,status,currency,amount,orderedAt,sourceUpdatedAt\n";
        String csv=header+"one,ref,PAID,CNY,15,"+ORDERED+","+UPDATED+"\ntwo,ref,PAID,CNY,7,"+ORDERED+","+UPDATED;
        var preview=previewOrders(200,admin,csv);
        assertEquals(2,preview.path("ready").asInt());
        assertEquals(0,db.count("SELECT count(*) FROM commerce_members WHERE company_id=?",company));
        var receipt=confirmOrders(200,preview.path("id").asText(),admin,false,"references");
        assertEquals(1,db.count("SELECT count(*) FROM commerce_members WHERE company_id=? AND reference_only",company));
        assertEquals(0,get(200,"/commerce/members",admin).path("total").asInt());
        String founder=user(company,"FOUNDER","ACTIVE",false),customer=createCustomer(admin);
        call(200,"PUT","/customers/"+customer+"/membership",founder,Map.of("mallMemberId","ref","version",0));
        var orders=get(200,"/commerce/orders?customerId="+customer,founder);
        assertEquals(2,orders.path("total").asInt());
        assertEquals(receipt.path("importId"),orders.at("/items/0/importId"));
        upload(200,admin,json.writeValueAsString(Map.of("members",List.of(member("ref")))));
        assertEquals("ACTIVE",get(200,"/commerce/members",admin).at("/items/0/status").asText());
        assertEquals(0,db.count("SELECT count(*) FROM commerce_members WHERE company_id=? AND reference_only",company));
    }

    @Test
    void sheetReplaysOriginalDecisionsAndNeverReservesAnEmptyBatch()throws Exception{
        String header=" externalOrderId ,externalMemberId,status,currency,amount,orderedAt,sourceUpdatedAt,,\n";
        String bad="invalid-order,,PAID,CNY,-1,2025-01-01 00:00:00,,\n";
        String invalid=previewOrders(200,admin,header+bad).path("id").asText();
        assertTrue(confirmOrders(400,invalid,admin,true,"no-valid").toString().contains("NO_IMPORTABLE_ORDERS"));
        assertEquals(0,db.count("SELECT count(*) FROM commerce_imports WHERE company_id=?",company));
        String csv=header+bad+"000000000000000000012345,,PAID,CNY,10,2025-01-01 00:00:00,,\n";
        var first=previewOrders(200,admin,csv);
        assertEquals(1,first.path("ready").asInt());
        var applied=confirmOrders(200,first.path("id").asText(),admin,true,"apply");
        var second=previewOrders(200,admin,csv);
        assertTrue(second.path("replayed").asBoolean());
        assertEquals(0,second.path("ready").asInt());assertEquals(1,second.path("unchanged").asInt());
        assertEquals("INVALID",second.at("/rows/0/status").asText());assertEquals("UNCHANGED",second.at("/rows/1/status").asText());
        confirmOrders(400,second.path("id").asText(),admin,false,"reject-replay");
        var replay=confirmOrders(200,second.path("id").asText(),admin,true,"replay");
        assertTrue(replay.path("replayed").asBoolean());assertEquals(applied.path("importId"),replay.path("importId"));
        assertEquals(1,db.count("SELECT count(*) FROM commerce_imports WHERE company_id=?",company));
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
