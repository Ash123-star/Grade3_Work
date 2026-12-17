package cn.workpanel.module.customer;

import cn.workpanel.core.Db;
import cn.workpanel.module.message.application.MessageApplicationService;
import cn.workpanel.support.*;
import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import java.net.http.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "app.admin-account=integration-admin","app.admin-password=Initial-test-password-2026",
    "app.admin-phone=13900000001","app.web-admin-account=crm-web","app.jobs-enabled=false"})
class CustomerV4IntegrationTest extends IntegrationTestSupport {
    @Autowired MessageApplicationService messages;
    @DynamicPropertySource static void isolate(DynamicPropertyRegistry p){QueueTestSchema.register(p);}
    String customer,path,other;
    @BeforeEach void customer() throws Exception {
        other=user(company,department,"","FOUNDER",false);
        var body=Map.of("kind","INDIVIDUAL","name","测试客户","phone","13912345678");
        call(403,"POST","/customers",admin,body);
        var created=call(201,"POST","/customers",founder,body);
        customer=created.path("id").asText();path="/customers/"+customer;
        assertEquals(founder,created.path("createdBy").asText());
    }
    JsonNode post(int expected,String url,String who,Object body,String key)throws Exception{
        var request=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api"+url))
            .header("Authorization","Bearer "+tokens.get(who)).header("Idempotency-Key",key).header("Content-Type","application/json")
            .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body))).build();
        var response=http.send(request,HttpResponse.BodyHandlers.ofString());
        assertEquals(expected,response.statusCode(),url+" "+response.body());return JSON.readTree(response.body());
    }
    String share(String who,int version)throws Exception{
        return post(201,path+"/sharing",other,Map.of("version",version,"recipientId",who,"reason","负责跟进",
            "startsAt",Instant.now().minusSeconds(20).toString(),"resources",List.of("collection:followup","field:name")),Db.id()).path("id").asText();
    }
    String submit(String who,String period,boolean scheduled)throws Exception{
        var body=new LinkedHashMap<String,Object>(Map.of("stage","回访","note","确认安排","followUpType","PHONE"));
        if(period!=null)body.put("banquetPeriodId",period);
        if(scheduled)body.put("nextFollowUpAt",LocalDate.now(ZoneId.of("Asia/Shanghai")).plusDays(1).toString());
        var key=Db.id();var receipt=post(202,path+"/progress",who,body,key);
        assertEquals(receipt,post(202,path+"/progress",who,body,key));
        assertEquals(founder,receipt.path("reviewerId").asText());return receipt.path("reviewId").asText();
    }
    void decide(String review,int code,String actor)throws Exception{
        call(code,"POST","/reviews/"+review+"/decision",actor,Map.of("expectedVersion",0,"approve",true,"reason","核对通过"));
    }
    @Test void onlyCreatorMayApproveAndRevocationInvalidatesDueNotice()throws Exception{
        call(404,"GET",path,employee,null);call(404,"GET",path,foreign,null);
        String window=share(employee,1);
        var detail=call(200,"GET",path,employee,null);assertFalse(detail.path("customer").has("phone"));
        var review=submit(employee,null,true);decide(review,403,other);decide(review,200,founder);
        assertEquals(1,call(200,"GET","/customers/followup-plans",employee,null).size());
        assertEquals(0,call(200,"GET","/customers/followup-plans",colleague,null).size());
        db.update("UPDATE customer_progress SET next_follow_up_at=now()-interval '1 minute' WHERE customer_id=?",customer);
        assertEquals(1,messages.enqueueFollowups());assertEquals(0,messages.enqueueFollowups());messages.deliverNow();
        assertEquals(1,call(200,"GET","/notifications?type=FOLLOWUP_DUE",employee,null).path("total").asInt());
        post(200,path+"/sharing/"+window+"/revoke",founder,Map.of("version",2,"reason","结束跟进"),Db.id());
        call(404,"GET",path,employee,null);
        assertEquals(0,call(200,"GET","/notifications?type=FOLLOWUP_DUE",employee,null).path("total").asInt());
    }
    @Test void banquetIsConsumedOnceAndPlansArePersonal()throws Exception{
        db.update("UPDATE users SET account='crm-web' WHERE id=?",admin);
        share(employee,1);share(colleague,2);
        String period=Db.id();
        db.update("INSERT INTO customer_member_periods(id,company_id,customer_id,member_no,starts_on,ends_on,source_ref) VALUES (?,?,?,'SYNTHETIC',current_date-10,current_date+10,?)",period,company,customer,Db.id());
        String a=submit(employee,period,true),b=submit(colleague,period,true);
        decide(a,200,founder);decide(b,409,founder);
        assertEquals(1,db.count("SELECT count(*) FROM customer_progress WHERE customer_id=?",customer));
        assertEquals(1,db.count("SELECT count(*) FROM outbox_events WHERE type='BANQUET_USED' AND object_id=?",customer));
        String older=submit(colleague,null,true);String newer=submit(colleague,null,false);
        decide(newer,200,founder);decide(older,200,founder);
        assertEquals(0,call(200,"GET","/customers/followup-plans",colleague,null).size());
        assertEquals(1,call(200,"GET","/customers/followup-plans",employee,null).size());
        messages.deliverNow();
        assertEquals(0,call(200,"GET","/notifications?type=BANQUET_USED",admin,null).path("total").asInt());
        db.update("UPDATE sessions SET web_admin=true WHERE user_id=?",admin);
        assertEquals(1,call(200,"GET","/notifications?type=BANQUET_USED",admin,null).path("total").asInt());
    }
    @AfterEach void clearDesignation(){db.update("UPDATE users SET account=? WHERE id=? AND account='crm-web'","org-"+admin,admin);}
    @Test void webPreflightNeverCreditsAnUnverifiedNameOrExposesLogistics()throws Exception{
        db.update("UPDATE users SET account='crm-web' WHERE id=?",admin);
        db.update("UPDATE sessions SET web_admin=true WHERE user_id=?",admin);
        call(403,"GET","/customer-operations",employee,null);
        call(403,"GET","/customers/followup-plans",admin,null);
        var overview=call(200,"GET","/customer-operations",admin,null);
        assertEquals(1,overview.at("/counts/NON_MEMBER").asInt());assertFalse(overview.toString().contains("测试客户"));
        assertEquals(0,call(200,"GET","/customer-operations/members",admin,null).path("total").asInt());
        var fields=Map.of("订单编号","0000000000000000123","用户名称","测试客户","商品信息","会员","订单金额","120.00",
            "实付金额","110.00","会员权益已省金额","20","下单时间","2026-01-01","手机号","13912345678","收货地址","私有地址","会员到期日","2027-01-01");
        var headers=cn.workpanel.module.commerce.domain.MemberOrderSheet.HEADERS;
        var row=headers.stream().map(k->fields.getOrDefault(k,"")).toList();
        var file=cn.workpanel.shared.application.SpreadsheetFiles.write("orders","xlsx",headers,List.of(row,row),cn.workpanel.module.commerce.domain.MemberOrderSheet.SHEET);
        var data=new java.io.ByteArrayOutputStream();
        data.write("--testboundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"orders.xlsx\"\r\nContent-Type: application/octet-stream\r\n\r\n".getBytes());
        data.write(file.bytes());
        data.write("\r\n--testboundary\r\nContent-Disposition: form-data; name=\"previousFile\"; filename=\"prior.xlsx\"\r\nContent-Type: application/octet-stream\r\n\r\n".getBytes());
        data.write(file.bytes());data.write("\r\n--testboundary--\r\n".getBytes());
        var req=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/commerce/imports/member-orders/preview"))
            .header("Authorization","Bearer "+tokens.get(admin)).header("Content-Type","multipart/form-data; boundary=testboundary")
            .POST(HttpRequest.BodyPublishers.ofByteArray(data.toByteArray())).build();
        var response=http.send(req,HttpResponse.BodyHandlers.ofString());
        assertEquals(200,response.statusCode(),response.body());
        assertEquals("PREVIEW_ONLY",response.headers().firstValue("X-Import-State").orElseThrow());
        var result=JSON.readTree(response.body());assertFalse(result.path("confirmable").asBoolean(true));
        assertEquals("UNCHANGED",result.at("/comparison/0/status").asText());
        assertEquals(1,result.path("orders").size());assertEquals("110.00",result.at("/orders/0/paidAmount").asText());
        for(String privateText:List.of("测试客户","13912345678","私有地址"))assertFalse(response.body().contains(privateText));
        assertEquals(0,db.count("SELECT count(*) FROM customer_member_periods WHERE company_id=?",company));
        assertEquals(1,db.count("SELECT count(*) FROM customers WHERE company_id=?",company));
    }
    @Test void disabledCreatorRequiresExplicitSuccessorWithoutLosingTheRequest()throws Exception{
        var request=post(202,path+"/access-requests",employee,Map.of("resources",List.of("field:name"),"reason","核对客户"),Db.id());
        String review=request.path("reviewId").asText();
        db.update("UPDATE users SET status='DISABLED' WHERE id=?",founder);
        call(403,"POST","/reviews/"+review+"/decision",other,Map.of("expectedVersion",1,"approve",true,"reason","尚未接任"));
        var transfer=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api"+path+"/review-founder"))
            .header("Authorization","Bearer "+tokens.get(other)).header("Idempotency-Key",Db.id()).header("Content-Type","application/json")
            .PUT(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(Map.of("version",1,"founderId",other,"reason","原创建人离职")))).build();
        var result=http.send(transfer,HttpResponse.BodyHandlers.ofString());assertEquals(200,result.statusCode(),result.body());
        call(200,"POST","/reviews/"+review+"/decision",other,Map.of("expectedVersion",2,"approve",true,"reason","确认访问"));
        var projection=call(200,"GET",path,employee,null);
        assertFalse(projection.path("canAppendProgress").asBoolean());
        assertFalse(projection.path("customer").has("phone"));
        assertEquals(founder,db.one("SELECT created_by FROM customers WHERE id=?",customer).get("created_by"));
        call(403,"PUT",path,other,Map.of("version",3,"kind","INDIVIDUAL","name","测试客户","status","ARCHIVED"));
    }
    @Test void twoApproversCompeteForTheSamePeriod() throws Exception {
        share(employee,1);share(colleague,2);
        String period=Db.id();
        db.update("INSERT INTO customer_member_periods(id,company_id,customer_id,member_no,starts_on,ends_on,source_ref) VALUES (?,?,?,'SYNTHETIC',current_date-10,current_date+10,?)",period,company,customer,Db.id());
        var pending=new ArrayList<java.util.concurrent.CompletableFuture<HttpResponse<String>>>();
        for(String id:List.of(submit(employee,period,false),submit(colleague,period,false))){
            var req=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/reviews/"+id+"/decision"))
                .header("Authorization","Bearer "+tokens.get(founder)).header("Content-Type","application/json")
                .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(Map.of("expectedVersion",0,"approve",true,"reason","核销")))).build();
            pending.add(http.sendAsync(req,HttpResponse.BodyHandlers.ofString()));
        }
        assertEquals(List.of(200,409),pending.stream().map(f->f.join().statusCode()).sorted().toList());
        assertEquals(1,db.count("SELECT count(*) FROM customer_progress WHERE customer_id=?",customer));
        assertEquals(1,db.count("SELECT count(*) FROM audit_records WHERE type='MEMBER_BANQUET_USED' AND object_id=?",customer));
    }
    @Test void labelAssociationSurvivesRenameAndSkipsAmbiguousNames()throws Exception{
        String label=call(200,"POST","/task-labels",founder,Map.of("name","测试客户","category","客户","color","#336699")).path("id").asText();
        assertEquals(customer,db.one("SELECT customer_id FROM task_labels WHERE id=?",label).get("customer_id"));
        call(200,"PUT",path,founder,Map.of("version",1,"name","更名客户","kind","INDIVIDUAL"));
        assertEquals(customer,db.one("SELECT customer_id FROM task_labels WHERE id=?",label).get("customer_id"));
        post(201,"/customers",other,Map.of("kind","INDIVIDUAL","name","更名客户","confirmDuplicate",true),Db.id());
        var name=call(200,"POST","/task-labels",founder,Map.of("name","更名客户","category","客户","color","#336699"));
        assertNull(db.one("SELECT customer_id FROM task_labels WHERE id=?",name.path("id").asText()).get("customer_id"));
    }
    @Test void filterBySubmissionTimeActorAndMethodNeverExpandsScope() throws Exception {
        share(employee,1);share(colleague,2);
        decide(submit(employee,null,false),200,founder);
        decide(submit(colleague,null,false),200,founder);
        String url=path+"/progress";
        var all=call(200,"GET",url,founder,null);
        assertEquals(2,all.size());
        String date=all.get(0).path("submittedAt").asText();
        assertEquals(1,call(200,"GET",url+"?actorId="+employee+"&followUpType=PHONE",founder,null).size());
        assertEquals(0,call(200,"GET",url+"?actorId="+employee,colleague,null).size());
        assertEquals(0,call(200,"GET",url+"?followUpType=WECHAT",founder,null).size());
        assertEquals(1,call(200,"GET",url+"?from="+date,founder,null).size());
        assertEquals(1,call(200,"GET",url+"?to="+date,founder,null).size());
        for(String q:List.of("from=bad","followUpType=INVALID","actorId=x&actorId=y","from="+date+"&to="+date))
            call(400,"GET",url+"?"+q,founder,null);
        call(404,"GET",url+"?actorId="+employee,foreign,null);
    }

    @Test void renewalDoesNotHideCurrentBanquetOrExposeProfile() throws Exception {
        db.update("UPDATE users SET account='crm-web' WHERE id=?",admin);
        String root="/customer-operations/members",url=root+"/"+customer+"/periods";
        call(403,"GET",url,admin,null);
        db.update("UPDATE sessions SET web_admin=true WHERE user_id=?",admin);
        call(404,"GET",url,admin,null);
        String current=Db.id(),next=Db.id();
        db.update("""
            INSERT INTO customer_member_periods(id,company_id,customer_id,member_no,starts_on,ends_on,source_ref,paid)
            VALUES (?,?,?,'PREFIX-123',current_date-20,current_date+10,?,200),
                   (?,?,?,'PREFIX-123',current_date+11,current_date+50,?,null)
            """,current,company,customer,Db.id(),next,company,customer,Db.id());
        share(employee,1);decide(submit(employee,current,false),200,founder);
        assertEquals(current,call(200,"GET",root+"?search=PREFIX",admin,null).at("/items/0/periodId").asText());
        var page=call(200,"GET",url+"?limit=1",admin,null);
        assertEquals(2,page.path("total").asInt());assertEquals("UPCOMING",page.at("/items/0/status").asText());
        assertFalse(page.at("/items/0/banquetUsed").asBoolean(true));
        var row=call(200,"GET",url+"?offset=1",admin,null).at("/items/0");
        assertEquals("CURRENT",row.path("status").asText());assertTrue(row.path("banquetUsed").asBoolean());
        assertFalse(row.toString().contains("确认安排"));assertFalse(row.toString().contains("13912345678"));
        var wallet=call(200,"GET","/customer-operations",admin,null).path("wallet");
        assertTrue(wallet.path("total").isNull()||!wallet.has("total"));assertEquals(2,wallet.path("unverifiedPeriods").asInt());
        call(403,"GET",url,founder,null);call(400,"GET",url+"?offset=-1",admin,null);
        call(404,"GET",root+"/"+Db.id()+"/periods",admin,null);
    }
    @Test void rejectedAndLateReportsNeverDebitTheRenewedPeriod() throws Exception {
        share(employee,1);
        String first=Db.id(),next=Db.id();
        db.update("""
            INSERT INTO customer_member_periods(id,company_id,customer_id,member_no,starts_on,ends_on,source_ref,remaining)
            VALUES (?,?,?,'TEST-RENEW',current_date-30,current_date+5,?,120.00)
            """,first,company,customer,Db.id());
        String rejected=submit(employee,first,false);
        call(200,"POST","/reviews/"+rejected+"/decision",founder,Map.of("expectedVersion",0,"approve",false,"reason","请重新核对日期"));
        String pending=submit(employee,first,false);
        db.update("UPDATE customer_member_periods SET ends_on=current_date-2 WHERE id=?",first);
        db.update("""
            INSERT INTO customer_member_periods(id,company_id,customer_id,member_no,starts_on,ends_on,source_ref,remaining)
            VALUES (?,?,?,'TEST-RENEW',current_date-1,current_date+90,?,150.00)
            """,next,company,customer,Db.id());
        decide(pending,409,founder);
        assertEquals(0,db.count("SELECT count(*) FROM customer_progress WHERE customer_id=?",customer));
        decide(submit(employee,next,false),200,founder);
        assertEquals(1,db.count("SELECT count(*) FROM customer_member_periods WHERE id=? AND used_at IS NULL AND remaining=120",first));
        assertEquals(1,db.count("SELECT count(*) FROM customer_member_periods WHERE id=? AND used_at IS NOT NULL AND remaining=150",next));
    }
}
