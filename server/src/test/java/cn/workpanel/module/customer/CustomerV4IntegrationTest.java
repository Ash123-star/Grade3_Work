package cn.workpanel.module.customer;

import cn.workpanel.core.Db;
import cn.workpanel.module.message.application.MessageApplicationService;
import cn.workpanel.module.review.application.ReviewRoutingService;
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
    @Autowired ReviewRoutingService reviewRouting;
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
            "startsAt",Instant.now().minusSeconds(20).toString(),"resources",List.of("field:name")),Db.id()).path("id").asText();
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
    @Test void legacyFollowupResourceIsRejectedForNewShares()throws Exception{
        var error=post(400,path+"/sharing",other,Map.of("version",1,"recipientId",employee,"reason","旧权限兼容",
            "startsAt",Instant.now().minusSeconds(20).toString(),"resources",List.of("collection:followup")),Db.id());
        assertEquals("INVALID_RESOURCES",error.path("code").asText());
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
    @Test void disabledCreatorCanBeFormallyReplacedWithoutLosingTheRequest()throws Exception{
        share(employee,1);
        var request=post(202,path+"/access-requests",employee,Map.of("resources",List.of("field:phone"),"reason","核对客户"),Db.id());
        String review=request.path("reviewId").asText();
        db.update("UPDATE users SET status='DISABLED' WHERE id=?",founder);
        call(403,"POST","/reviews/"+review+"/decision",other,Map.of("expectedVersion",2,"approve",true,"reason","尚未接任"));
        var transfer=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api"+path+"/review-founder"))
            .header("Authorization","Bearer "+tokens.get(other)).header("Idempotency-Key",Db.id()).header("Content-Type","application/json")
            .PUT(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(Map.of("version",2,"founderId",other,"reason","原创建人离职")))).build();
        var result=http.send(transfer,HttpResponse.BodyHandlers.ofString());assertEquals(200,result.statusCode(),result.body());
        call(200,"POST","/reviews/"+review+"/decision",other,Map.of("expectedVersion",3,"approve",true,"reason","确认访问"));
        var projection=call(200,"GET",path,employee,null);
        assertTrue(projection.path("canAppendProgress").asBoolean());
        assertTrue(projection.path("customer").has("phone"));
        assertEquals(founder,db.one("SELECT created_by FROM customers WHERE id=?",customer).get("created_by"));
        call(403,"PUT",path,other,Map.of("version",4,"kind","INDIVIDUAL","name","测试客户","status","ARCHIVED"));
    }

    @Test void customerRequestsUseAnEligibleFounderAndKeepTheSameReviewWhenReassigned()throws Exception{
        String next=user(company,department,"","FOUNDER",false);
        db.update("UPDATE users SET name='原审核人' WHERE id=?",founder);
        db.update("UPDATE users SET name='配置审核人' WHERE id=?",other);
        db.update("INSERT INTO company_review_fallbacks(company_id,reviewer_id,version,updated_by) VALUES (?,?,1,?)",company,other,admin);
        db.update("INSERT INTO reporting_relations(employee_id,manager_id,company_id) VALUES (?,?,?)",employee,leader,company);
        share(employee,1);
        share(colleague,2);
        var body=Map.of("resources",List.of("field:phone"),"reason","核对客户");
        String access=path+"/access-requests";
        String original="/reviews/"+post(202,access,employee,body,Db.id()).path("reviewId").asText();
        assertEquals(founder,call(200,"GET",original,employee,null).path("reviewer_id").asText());
        db.update("UPDATE users SET account='crm-web' WHERE id=?",admin);
        db.update("UPDATE sessions SET web_admin=true WHERE user_id=?",admin);
        call(200,"POST","/admin/console/employees/"+founder+"/revisions",admin,
            Map.of("version",1,"reason","原审核人离职","status","DISABLED"));

        String backup="/reviews/"+post(202,access,colleague,body,Db.id()).path("reviewId").asText();
        var immediate=call(200,"GET",backup,colleague,null);
        assertEquals(other,immediate.path("reviewer_id").asText());
        assertEquals("FALLBACK",immediate.at("/customer_reviewer/role").asText());
        assertEquals("原审核人",immediate.at("/customer_reviewer/previous_name").asText());

        String id=original.substring("/reviews/".length());
        var moved=call(200,"GET",original,employee,null);
        assertEquals(other,moved.path("reviewer_id").asText());
        assertEquals("SUPERSEDED",moved.at("/steps/0/state").asText());
        assertEquals(3,moved.path("expected_version").asInt());
        db.update("UPDATE users SET status='ACTIVE' WHERE id=?",founder);
        db.update("INSERT INTO sessions(token_hash,user_id,expires_at) VALUES (?,?,now()+interval '1 hour') ON CONFLICT DO NOTHING",
            Db.hash(tokens.get(founder)),founder);
        var decision=Map.of("approve",true,"expectedVersion",3);
        call(403,"POST",original+"/decision",founder,decision);
        call(403,"POST",original+"/decision",leader,decision);
        call(403,"POST",original+"/decision",next,decision);

        db.update("UPDATE users SET status='DISABLED' WHERE id IN (?,?)",founder,other);
        var second=call(200,"POST",original+"/reroute",employee,Map.of());
        assertEquals(next,second.path("reviewer_id").asText());
        assertEquals("配置审核人",second.at("/customer_reviewer/previous_name").asText());
        db.update("UPDATE users SET status='DISABLED' WHERE id=?",next);
        var unavailable=call(200,"POST",original+"/reroute",employee,Map.of());
        assertEquals("PENDING",unavailable.path("status").asText());
        assertFalse(unavailable.path("reviewer_configured").asBoolean());

        db.update("UPDATE users SET status='ACTIVE' WHERE id=?",next);
        db.update("UPDATE review_requests SET routing_checked_at=NULL WHERE id=?",id);
        reviewRouting.retryDue();
        var recovered=call(200,"GET",original,employee,null);
        assertEquals(next,recovered.path("reviewer_id").asText());
        assertEquals(1,db.count("SELECT count(*) FROM review_steps WHERE request_id=? AND state='PENDING'",id));
        var approved=call(200,"POST",original+"/decision",next,decision);
        assertEquals("APPROVED",approved.path("status").asText());
        assertEquals("配置审核人",approved.at("/customer_reviewer/previous_name").asText());
        assertTrue(call(200,"GET",path,employee,null).path("customer").has("phone"));
        assertEquals(founder,db.one("SELECT created_by FROM customers WHERE id=?",customer).get("created_by"));
    }

    @Test void oldReviewWithMissingCustomerDoesNotBlockRoutingRecovery(){
        String request=Db.id();
        db.update("""
            INSERT INTO review_requests(id,company_id,applicant_id,kind,target_id,expected_version,before_value,candidate,reason,approval_mode)
            VALUES (?,?,?,'CUSTOMER_UPDATE',?,0,'{}','{}','历史数据','CUSTOMER_TEAM')
            """,request,company,employee,Db.id());
        assertDoesNotThrow(reviewRouting::retryDue);
        assertEquals(0,db.count("SELECT count(*) FROM review_steps WHERE request_id=?",request));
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
    @Test void redemptionHistoryIsPagedOrderedAndCompanyScoped() throws Exception {
        db.update("UPDATE users SET account='crm-web' WHERE id=?",admin);
        db.update("UPDATE sessions SET web_admin=true WHERE user_id=?",admin);
        String period=Db.id(),recent=Db.id(),older=Db.id();
        db.update("""
            INSERT INTO customer_member_periods(id,company_id,customer_id,member_no,starts_on,ends_on,source_ref,allowance,paid,redeemed,remaining)
            VALUES (?,?,?,'REDEEM-001',current_date-20,current_date+10,?,10000,10000,2345.67,7654.33)
            """,period,company,customer,Db.id());
        db.update("""
            INSERT INTO customer_member_redemptions(id,company_id,customer_id,period_id,redeemed_on,amount,order_no)
            VALUES (?,?,?,?,current_date-2,1000.25,'ORD-RECENT'),
                   (?,?,?,?,current_date-5,1345.42,'ORD-OLDER')
            """,recent,company,customer,period,older,company,customer,period);
        var page=call(200,"GET","/customer-operations/members/"+customer+"/redemptions?limit=1",admin,null);
        assertEquals(2,page.path("total").asInt());assertEquals(1,page.path("items").size());
        var first=page.at("/items/0");
        assertEquals(recent,first.path("id").asText());assertEquals(period,first.path("periodId").asText());
        assertEquals("REDEEM-001",first.path("memberNo").asText());assertEquals("ORD-RECENT",first.path("orderNo").asText());
        assertEquals("1000.25",first.path("amount").asText());assertTrue(first.path("redeemedOn").asText().matches("\\d{4}-\\d{2}-\\d{2}"));
        var second=call(200,"GET","/customer-operations/members/"+customer+"/redemptions?offset=1&limit=1",admin,null).at("/items/0");
        assertEquals("ORD-OLDER",second.path("orderNo").asText());assertEquals("1345.42",second.path("amount").asText());
        call(403,"GET","/customer-operations/members/"+customer+"/redemptions",employee,null);
        call(404,"GET","/customer-operations/members/"+Db.id()+"/redemptions",admin,null);
        call(400,"GET","/customer-operations/members/"+customer+"/redemptions?limit=0",admin,null);
        String empty=call(201,"POST","/customers",founder,Map.of("kind","INDIVIDUAL","name","无兑现客户")).path("id").asText();
        assertEquals(0,call(200,"GET","/customer-operations/members/"+empty+"/redemptions",admin,null).path("total").asInt());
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
    @Test void futureVisibilityControlsProgressTasksAndMemberHistory() throws Exception {
        String label=call(200,"POST","/task-labels",founder,Map.of(
            "category","客户关联"+Db.id().substring(0,6),"name","关联任务"+Db.id().substring(0,6),"color","#123456")).path("id").asText();
        call(200,"PUT",path+"/task-labels/"+label,founder,Map.of("bound",true,"version",1));
        String oldTask=linkedTask(label);
        String periodBefore=Db.id(),periodAfter=Db.id();
        db.update("""
            INSERT INTO customer_member_periods(id,company_id,customer_id,member_no,starts_on,ends_on,source_ref,allowance,paid,redeemed,remaining)
            VALUES (?,?,?,?,current_date-30,current_date-20,?,10000,10000,1000,9000)
            """,periodBefore,company,customer,"FUT-"+periodBefore.substring(0,8),Db.id());
        String preProgress=post(201,path+"/progress",founder,
            Map.of("stage","初次沟通","note","分享前记录","followUpType","PHONE"),Db.id()).path("id").asText();
        int version=call(200,"GET",path,founder,null).path("expectedVersion").asInt();
        String window=post(201,path+"/sharing",other,Map.of("version",version,"recipientId",employee,
            "startsAt",Instant.now().minusSeconds(30).toString(),"reason","边界验证",
            "resources",List.of("collection:progress","collection:tasks","collection:memberHistory")),Db.id()).path("id").asText();
        db.update("UPDATE tasks SET created_at=(SELECT created_at-interval '1 minute' FROM customer_share_windows WHERE id=?) WHERE id=?",window,oldTask);
        db.update("UPDATE task_label_links SET created_at=(SELECT created_at-interval '1 minute' FROM customer_share_windows WHERE id=?) WHERE task_id=?",window,oldTask);
        db.update("UPDATE customer_member_periods SET created_at=(SELECT created_at-interval '1 minute' FROM customer_share_windows WHERE id=?) WHERE id=?",window,periodBefore);
        String newTask=linkedTask(label);
        db.update("""
            INSERT INTO customer_member_periods(id,company_id,customer_id,member_no,starts_on,ends_on,source_ref,allowance,paid,redeemed,remaining)
            VALUES (?,?,?,?,current_date-10,current_date+10,?,10000,10000,2000,8000)
            """,periodAfter,company,customer,"FUT-"+periodAfter.substring(0,8),Db.id());
        db.update("UPDATE tasks SET created_at=(SELECT created_at+interval '1 minute' FROM customer_share_windows WHERE id=?) WHERE id=?",window,newTask);
        db.update("UPDATE task_label_links SET created_at=(SELECT created_at+interval '1 minute' FROM customer_share_windows WHERE id=?) WHERE task_id=?",window,newTask);
        db.update("UPDATE customer_member_periods SET created_at=(SELECT created_at+interval '1 minute' FROM customer_share_windows WHERE id=?) WHERE id=?",window,periodAfter);
        String postProgress=post(201,path+"/progress",founder,
            Map.of("stage","后续沟通","note","分享后新增","followUpType","PHONE"),Db.id()).path("id").asText();
        var snapshot=call(200,"GET",path,employee,null);
        Set<String> progress=new HashSet<>();
        snapshot.path("progress").forEach(x->progress.add(x.path("id").asText()));
        assertTrue(progress.contains(preProgress));assertFalse(progress.contains(postProgress));
        assertEquals(1,snapshot.path("memberHistory").size());
        assertEquals(periodBefore,snapshot.at("/memberHistory/0/id").asText());
        var tasks=call(200,"GET",path+"/tasks",employee,null);
        assertEquals(1,tasks.path("total").asInt());assertEquals(oldTask,tasks.at("/items/0/id").asText());
        call(200,"GET",path+"/tasks/"+oldTask,employee,null);
        call(404,"GET",path+"/tasks/"+newTask,employee,null);
        String review=post(202,path+"/progress",employee,
            Map.of("stage","员工回访","note","本人新增","followUpType","PHONE"),Db.id()).path("reviewId").asText();
        decide(review,200,founder);
        var afterOwn=call(200,"GET",path,employee,null);
        assertEquals(2,afterOwn.path("progress").size());
        assertEquals(employee,afterOwn.at("/progress/0/actorId").asText());
        Set<String> ownProgress=new HashSet<>();
        afterOwn.path("progress").forEach(x->ownProgress.add(x.path("id").asText()));
        assertTrue(ownProgress.contains(preProgress));assertFalse(ownProgress.contains(postProgress));
        int futureVersion=call(200,"GET",path,founder,null).path("expectedVersion").asInt();
        post(201,path+"/sharing",other,Map.of("version",futureVersion,"recipientId",colleague,
            "startsAt",Instant.now().minusSeconds(30).toString(),"reason","持续可见","includeFuture",true,
            "resources",List.of("collection:progress","collection:tasks","collection:memberHistory")),Db.id());
        linkedTask(label);
        var future=call(200,"GET",path,colleague,null);
        assertEquals(3,future.path("progress").size());
        assertEquals(2,future.path("memberHistory").size());
        assertEquals(3,call(200,"GET",path+"/tasks",colleague,null).path("total").asInt());
        assertEquals(1,call(200,"GET",path+"/tasks",employee,null).path("total").asInt());
        int latestVersion=call(200,"GET",path,founder,null).path("expectedVersion").asInt();
        String latest=post(201,path+"/sharing",other,Map.of("version",latestVersion,"recipientId",employee,
            "startsAt",Instant.now().minusSeconds(30).toString(),"reason","最新会员快照",
            "resources",List.of("collection:memberHistory")),Db.id()).path("id").asText();
        db.update("UPDATE customer_share_windows SET created_at=(SELECT created_at+interval '1 minute' FROM customer_member_periods WHERE id=?) WHERE id=?",periodAfter,latest);
        assertEquals(2,call(200,"GET",path,employee,null).path("memberHistory").size());
    }
    private String linkedTask(String label){
        String task=Db.id();
        db.update("INSERT INTO tasks(id,company_id,owner_id,issuer_id,title,deadline,body) VALUES (?,?,?,?,?,now(),'{}')",
            task,company,founder,admin,"客户任务-"+task.substring(0,6));
        db.update("INSERT INTO task_label_links(company_id,task_id,label_id) VALUES (?,?,?)",company,task,label);
        return task;
    }
}
