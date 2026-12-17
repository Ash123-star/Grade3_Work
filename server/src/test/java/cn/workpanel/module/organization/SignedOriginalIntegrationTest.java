package cn.workpanel.module.organization;

import cn.workpanel.core.Db;
import cn.workpanel.module.organization.domain.ContractDates;
import cn.workpanel.support.IntegrationTestSupport;
import cn.workpanel.support.QueueTestSchema;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT, properties={
    "app.admin-account=integration-admin","app.admin-password=Initial-test-password-2026",
    "app.admin-phone=13900000001","app.web-admin-account=contract-admin","app.jobs-enabled=false"})
class SignedOriginalIntegrationTest extends IntegrationTestSupport {
    @DynamicPropertySource static void isolate(DynamicPropertyRegistry p){QueueTestSchema.register(p);}

    private String file(String person,String content){
        String id=Db.id();
        db.update("""
            INSERT INTO attachments(id,company_id,owner_id,filename,content_type,data,file_hash,contract_intake,signed_for)
            VALUES (?,?,?,?,'application/pdf',?,?,true,?)
            """,id,company,admin,id+".pdf",content.getBytes(StandardCharsets.UTF_8),Db.hash(content),person);
        return id;
    }
    @Test void runtimeContractIncludesSignedOriginals() throws Exception {
        var response=http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/openapi")).build(),
            HttpResponse.BodyHandlers.ofString());
        assertEquals(200,response.statusCode());
        var contract=JSON.readTree(response.body());
        assertTrue(contract.path("paths").has("/api/admin/console/employees/{employeeId}/signed-originals"));
        assertTrue(contract.path("paths").has("/api/hr/contracts/{id}/versions/{version}/original"));
        assertTrue(contract.at("/components/schemas/SignedContract/required").toString().contains("signedConfirmed"));
        assertEquals("#/components/schemas/SignedContract",contract.at("/paths/~1api~1hr~1contracts~1{id}/put/requestBody/content/application~1json/schema/$ref").asText());
        java.nio.file.Files.writeString(java.nio.file.Path.of("target/openapi.json"),JSON.writerWithDefaultPrettyPrinter().writeValueAsString(contract));
    }

    @Test void archiveAndReplaceWithoutLosingPreviousOriginal() throws Exception {
        db.update("UPDATE users SET account='contract-admin' WHERE id=?",admin);
        var today=ContractDates.today();
        String original=file(employee,"version one");
        var body=new HashMap<String,Object>(Map.of("version",0,"title","劳动合同","employeeId",employee,
            "startsOn",today.toString(),"endsOn",today.plusYears(1).toString(),"signedOn",today.toString(),"attachmentId",original));
        String path="/hr/contracts";
        call(403,"POST",path,admin,body);
        db.update("UPDATE sessions SET web_admin=true WHERE user_id=?",admin);
        call(400,"POST",path,admin,body);
        body.put("signedConfirmed",true);
        String id=call(200,"POST",path,admin,body).get("id").asText();
        path+="/"+id;
        body.put("version",1);
        call(400,"PUT",path,admin,body);
        body.put("attachmentId",file(employee,"version one"));
        assertEquals("DUPLICATE_ORIGINAL",call(400,"PUT",path,admin,body).path("code").asText());
        body.put("attachmentId",file(colleague,"wrong person"));
        call(400,"PUT",path,admin,body);
        body.put("employeeId",colleague);
        call(400,"PUT",path,admin,body);
        assertEquals(original,call(200,"GET",path,admin,null).path("attachment_id").asText());
        body.put("employeeId",employee);
        body.put("attachmentId",file(employee,"version two"));
        assertEquals(2,call(200,"PUT",path,admin,body).path("version").asInt());
        call(409,"PUT",path,admin,body);
        body.put("version",2);
        body.put("attachmentId",file(employee,"version one"));
        call(400,"PUT",path,admin,body);
        assertEquals(2,call(200,"GET",path+"/history",admin,null).size());
        String download=path+"/versions/1/original?preview=true";
        var req=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api"+download))
            .header("Authorization","Bearer "+tokens.get(admin)).build();
        var response=http.send(req,HttpResponse.BodyHandlers.ofString());
        assertEquals("version one",response.body());
        assertTrue(response.headers().firstValue("cache-control").orElse("").contains("no-store"));
        call(404,"GET",path+"/versions/3/original",admin,null);
        var updates=new ArrayList<java.util.concurrent.CompletableFuture<HttpResponse<String>>>();
        for(String candidate:List.of("third A","third B")) {
            body.put("attachmentId",file(employee,candidate));
            var update=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api"+path))
                .header("Authorization","Bearer "+tokens.get(admin)).header("Content-Type","application/json")
                .PUT(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body))).build();
            updates.add(http.sendAsync(update,HttpResponse.BodyHandlers.ofString()));
        }
        assertEquals(List.of(200,409),updates.stream().map(f->f.join().statusCode()).sorted().toList());
        assertEquals(3,call(200,"GET",path+"/history",admin,null).size());
        assertEquals(1,call(200,"GET","/hr/contracts?filter=HISTORY",admin,null).path("total").asInt());
        db.update("UPDATE attachments SET storage_state='DELETED',data=''::bytea,size_bytes=0 WHERE id IN (SELECT original_id FROM employee_contract_versions WHERE contract_id=? AND version<3)",id);
        assertEquals(0,call(200,"GET","/hr/contracts?filter=HISTORY",admin,null).path("total").asInt());
        assertEquals("MISSING",call(200,"GET",path+"/history",admin,null).at("/1/originalState").asText());
        call(400,"GET","/hr/contracts?filter=UNKNOWN",admin,null);
        var end=Map.of("version",3,"effectiveOn",today.toString(),"reason","双方确认终止");
        assertEquals("TERMINATED",call(200,"POST",path+"/terminate",admin,end).path("status").asText());
        call(409,"POST",path+"/terminate",admin,end);
        assertEquals(1,call(200,"GET","/hr/contracts?filter=TERMINATED",admin,null).path("total").asInt());
        db.update("UPDATE users SET account=? WHERE id=?",Db.id(),admin);
        call(403,"GET",download,admin,null);
    }
}
