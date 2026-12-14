package cn.workpanel.module.customer;
import cn.workpanel.core.*;
import cn.workpanel.module.memory.application.*;
import cn.workpanel.module.memory.infrastructure.*;

import cn.workpanel.*;
import com.fasterxml.jackson.databind.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.context.annotation.Import;
import cn.workpanel.module.attachment.StorageTestConfiguration;
import cn.workpanel.module.attachment.application.StorageCleanup;
import java.net.*;
import java.net.http.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

/** Real HTTP -> PostgreSQL. Historical token alias "admin" now represents a founder for profile operations. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "app.admin-account=integration-admin","app.admin-password=Initial-test-password-2026",
    "app.admin-phone=13900000001","app.deepseek-key=local-mock-only","app.jobs-enabled=false"
})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Import(StorageTestConfiguration.class)
class CustomerIntegrationTest {
    @LocalServerPort int port;
    @Autowired Db db;
    @Autowired ObjectMapper json;
    @Autowired StringRedisTemplate redis;
    @Autowired org.springframework.transaction.PlatformTransactionManager transactionManager;
    @Autowired cn.workpanel.module.review.application.ReviewRoutingService routing;
    @Autowired cn.workpanel.module.attachment.infrastructure.ObjectStorage objectStorage;
    final HttpClient http=HttpClient.newHttpClient();
    final String company="cust-"+UUID.randomUUID(),other="cust-other-"+UUID.randomUUID();
    final Map<String,String> tokens=new HashMap<>();
    String uid(String who){return (who.equals("otherAdmin")?other:company)+"-"+who;}
    @BeforeAll void fixtures(){
        for(String c:List.of(company,other)) db.update("INSERT INTO companies(id,name) VALUES (?,?)",c,"Customer test");
        for(String who:List.of("admin","employee","pending","otherAdmin","actualAdmin","secondFounder","colleague")) {
            String tenant=who.equals("otherAdmin")?other:company;
            String role=who.equals("actualAdmin")?"ADMIN":Set.of("employee","pending","colleague").contains(who)?"EMPLOYEE":"FOUNDER";
            db.update("INSERT INTO users(id,company_id,account,password_hash,name,phone,role,status,must_change_password) VALUES (?,?,?,'x',?,?,?,?,false)",uid(who),tenant,uid(who),who,"p-"+uid(who),role,who.equals("pending")?"PENDING":"ACTIVE");
            String token=UUID.randomUUID().toString();tokens.put(who,token);
            db.update("INSERT INTO sessions VALUES (?,?,now()+interval '1 hour')",Db.hash(token),uid(who));
        }
    }
    @BeforeEach void reset(){
        for(String c:List.of(company,other)) {
            db.update("DELETE FROM customer_participation_attachments WHERE company_id=?",c);
            db.update("DELETE FROM member_delivery_debits WHERE company_id=?",c);
            db.update("DELETE FROM offline_delivery_participants WHERE company_id=?",c);
            db.update("DELETE FROM offline_deliveries WHERE company_id=?",c);
            db.update("DELETE FROM reporting_relations WHERE company_id=?",c);
            db.update("DELETE FROM customer_benefit_redemptions WHERE company_id=?",c);
            db.update("DELETE FROM customer_progress WHERE company_id=?",c);
            db.update("DELETE FROM customer_benefits WHERE company_id=?",c);
            db.update("DELETE FROM customer_memberships WHERE company_id=?",c);
            db.update("DELETE FROM customers WHERE company_id=?",c);
        }
        tokens.keySet().forEach(who->redis.delete("workpanel:api:"+uid(who)));
    }
    HttpResponse<String> send(String method,String path,String who,Object body,String key)throws Exception{
        var request=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api"+path)).timeout(Duration.ofSeconds(20));
        if(who!=null)request.header("Authorization","Bearer "+tokens.get(who));
        if(key!=null)request.header("Idempotency-Key",key);
        if(body!=null)request.header("Content-Type","application/json");
        return http.send(request.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build(),HttpResponse.BodyHandlers.ofString());
    }
    JsonNode call(int status,String method,String path,String who,Object body,String key)throws Exception{
        var r=send(method,path,who,body,key);assertEquals(status,r.statusCode(),r.body());return json.readTree(r.body());
    }
    @Test void operationsUseLiveAdminScopeAndReminderOccurrence() throws Exception {
        String root="/customer-operations",list=root+"/customers?filter=",admin="actualAdmin";
        String id=create().path("id").asText();
        call(201,"POST","/customers","otherAdmin",customerBody(),null);
        for(String who:List.of("admin","employee")){
            for(String path:List.of(root,list+"ALL",root+"/handoff"))call(403,"GET",path,who,null,null);
        }
        for(String filter:List.of("OWNER","ALL&handled=true","ALL&limit=101","ALL&offset=-1","BAD"))
            call(400,"GET",list+filter,admin,null,null);
        db.update("""
            UPDATE customers SET tier='VIP',created_at=now()-interval '16 days',
              birth_date=(now() AT TIME ZONE 'Asia/Shanghai')::date-interval '24 years' WHERE id=?
            """,id);
        var overview=call(200,"GET",root,admin,null,null);
        for(String key:List.of("ALL","VIP","BIRTHS","SILENT15")){
            assertEquals(1,overview.at("/counts/"+key).asInt(),key);
            assertEquals(1,call(200,"GET",list+key,admin,null,null).path("total").asInt());
        }
        assertEquals(0,overview.at("/counts/SILENT30").asInt());
        assertEquals(14,overview.path("trend").size());
        assertEquals(0,call(200,"GET",list+"BIRTHDAY",admin,null,null).at("/items/0/birthDays").asInt(-1));
        String path=root+"/reminder",event=Db.id();
        db.update("INSERT INTO customer_progress(id,company_id,customer_id,stage,actor_id,next_follow_up_at) VALUES(?,?,?,'visit',?,now()-interval '1 day')",
            event,company,id,uid("admin"));
        var row=call(200,"GET",list+"FOLLOW",admin,null,null).at("/items/0");
        assertEquals(event,row.path("occurrence").asText());
        assertEquals(-1,row.path("dueDays").asInt());
        var mark=Map.of("id",id,"category","FOLLOW","occurrence",event,"version",0,"handled",true);
        call(403,"POST",path,"employee",mark,"blocked");
        var done=call(200,"POST",path,admin,mark,"mark");
        assertEquals(done,call(200,"POST",path,admin,mark,"mark"));
        call(409,"POST",path,admin,mark,"stale");
        assertEquals(0,call(200,"GET",list+"FOLLOW",admin,null,null).path("total").asInt());
        assertEquals(1,call(200,"GET",list+"FOLLOW&handled=true",admin,null,null).at("/items/0/revision").asInt());
        var restore=Map.of("id",id,"category","FOLLOW","occurrence",event,"version",1,"handled",false);
        call(409,"POST",path,admin,restore,"mark");
        call(200,"POST",path,admin,restore,"restore");
        call(200,"POST",path,admin,Map.of("id",id,"category","FOLLOW","occurrence",event,"version",2,"handled",true),"again");
        db.update("INSERT INTO customer_progress(id,company_id,customer_id,stage,actor_id,next_follow_up_at) VALUES(?,?,?,'new',?,now())",
            Db.id(),company,id,uid("admin"));
        assertEquals(0,call(200,"GET",list+"FOLLOW",admin,null,null).at("/items/0/revision").asInt(-1));
        call(409,"POST",path,admin,mark,"replaced");
        db.update("UPDATE users SET role='EMPLOYEE' WHERE id=?",uid(admin));
        try{
            call(403,"GET",root,admin,null,null);
            call(403,"POST",path,admin,mark,"mark");
        }finally{db.update("UPDATE users SET role='ADMIN' WHERE id=?",uid(admin));}
    }

    @Test void operationsSerializeSimultaneousAdmins() throws Exception {
        String id=create().path("id").asText(),path="/customer-operations/reminder";
        db.update("UPDATE customers SET created_at=now()-interval '31 days' WHERE id=?",id);
        var row=call(200,"GET","/customer-operations/customers?filter=QUIET","actualAdmin",null,null).at("/items/0");
        var body=Map.of("id",id,"category","QUIET","occurrence",row.path("occurrence").asText(),"version",0,"handled",true);
        db.update("UPDATE users SET role='ADMIN' WHERE id=?",uid("colleague"));
        try(var executor=Executors.newVirtualThreadPerTaskExecutor()){
            var start=new CountDownLatch(1);
            var calls=List.of("actualAdmin","colleague").stream().map(who->executor.submit(()->{
                start.await();
                return send("POST",path,who,body,"simultaneous").statusCode();
            })).toList();
            start.countDown();
            var results=new ArrayList<Integer>();
            for(var call:calls)results.add(call.get(25,TimeUnit.SECONDS));
            assertEquals(List.of(200,409),results.stream().sorted().toList());
            assertEquals(1,db.count("SELECT count(*) FROM audit_records WHERE type='CUSTOMER_REMINDER' AND object_id=?",id));
        }finally{db.update("UPDATE users SET role='EMPLOYEE' WHERE id=?",uid("colleague"));}
    }

    @Test void operationsHandoffIsAtomicCompanyBoundAndReplayable() throws Exception {
        String root="/customer-operations",path=root+"/handoff",admin="actualAdmin";
        String from=uid("employee"),to=uid("colleague");
        var ids=new ArrayList<String>();
        for(int i=0;i<2;i++){
            var owners=i==0?List.of(from,to,uid("admin")):List.of(from);
            var c=call(201,"POST","/customers","admin",Map.of("name","Transfer "+i,"kind","INDIVIDUAL","ownerIds",owners),null);
            ids.add(c.path("id").asText());
        }
        String foreign=call(201,"POST","/customers","otherAdmin",customerBody(),null).path("id").asText();
        var batch=new HashMap<String,Object>();
        batch.put("source",from);batch.put("recipient",to);batch.put("reason","handoff");
        batch.put("customers",List.of(Map.of("id",foreign,"version",1)));
        call(404,"POST",path,admin,batch,"foreign");
        var sorted=ids.stream().sorted().toList();
        batch.put("customers",List.of(Map.of("id",sorted.getFirst(),"version",1),Map.of("id",sorted.getLast(),"version",2)));
        call(409,"POST",path,admin,batch,"stale");
        assertEquals(2,db.count("SELECT count(*) FROM customers WHERE company_id=? AND owner_id=? AND version=1",company,from));
        assertEquals(2,call(200,"GET",root+"/customers?filter=OWNER&owner="+from,admin,null,null).path("total").asInt());
        batch.put("customers",ids.stream().map(id->Map.of("id",id,"version",1)).toList());
        for(String target:List.of(from,uid("pending"),uid("otherAdmin"))){
            batch.put("recipient",target);call(400,"POST",path,admin,batch,"bad");
        }
        batch.put("recipient",to);
        call(403,"POST",path,"admin",batch,"blocked");
        db.update("UPDATE customers SET status='ARCHIVED' WHERE id=?",sorted.getLast());
        call(409,"POST",path,admin,batch,"archived");
        assertEquals(2,db.count("SELECT count(*) FROM customers WHERE company_id=? AND owner_id=? AND version=1",company,from));
        db.update("UPDATE customers SET status='ACTIVE' WHERE id=?",sorted.getLast());
        var receipt=call(200,"POST",path,admin,batch,"transfer");
        assertEquals(receipt,call(200,"POST",path,admin,batch,"transfer"));
        assertEquals(2,db.count("SELECT count(*) FROM customers WHERE company_id=? AND owner_id=? AND version=2",company,to));
        assertEquals(2,db.count("SELECT count(*) FROM customer_owners WHERE customer_id=?",ids.getFirst()));
        assertEquals(0,db.count("SELECT count(*) FROM customer_owners WHERE company_id=? AND user_id=?",company,from));
        assertEquals(2,call(200,"GET",path,admin,null,null).at("/history/0/amount").asInt());
        assertEquals(1,db.count("SELECT count(*) FROM audit_records WHERE company_id=? AND type='CUSTOMER_HANDOFF'",company));
        call(404,"GET","/customers/"+ids.getLast(),"employee",null,null);
        call(200,"GET","/customers/"+ids.getLast(),"colleague",null,null);
    }

    @Test void administratorReadsAllCompanyCustomersWithoutGrantButCannotAssignOrWrite() throws Exception {
        String id=create().path("id").asText(),path="/customers/"+id;
        String second=call(201,"POST","/customers","admin",Map.of("kind","ENTERPRISE","name","Other local","tier","VIP","ownerId",uid("employee"),"contacts",List.of(Map.of("name","Buyer"))),null).path("id").asText();
        String foreign=call(201,"POST","/customers","otherAdmin",Map.of("kind","INDIVIDUAL","name","Foreign secret","externalId","foreign-only"),null).path("id").asText();
        call(201,"POST",path+"/entries","admin",Map.of("title","Preference","content","Private tea","version",0),null);
        String file=upload("admin");
        call(201,"POST",path+"/progress","admin",Map.of("stage","Visited","attachmentIds",List.of(file)),"admin-read-file");
        var first=call(200,"GET","/customers?limit=1","actualAdmin",null,null);
        var next=call(200,"GET","/customers?limit=1&cursor=1","actualAdmin",null,null);
        assertEquals(2,first.path("total").asInt());assertEquals("1",first.path("nextCursor").asText());assertTrue(next.path("nextCursor").isNull());
        assertEquals(Set.of(id,second),Set.of(first.at("/items/0/id").asText(),next.at("/items/0/id").asText()));
        assertEquals(1,call(200,"GET","/customers?search=13800000000","actualAdmin",null,null).path("total").asInt());
        assertEquals(1,call(200,"GET","/customers?search=Buyer&tier=VIP&ownerId="+uid("employee"),"actualAdmin",null,null).path("total").asInt());
        assertEquals(1,call(200,"GET","/customers?search=Private","actualAdmin",null,null).path("total").asInt());
        assertEquals(0,call(200,"GET","/customers?search=Foreign","actualAdmin",null,null).path("total").asInt());
        var export=send("GET","/customers/export?format=csv","actualAdmin",null,null);
        assertEquals(200,export.statusCode());assertTrue(export.body().contains("13800000000"));assertTrue(export.body().contains("Other local"));assertFalse(export.body().contains("Foreign secret"));
        var filtered=send("GET","/customers/export?format=csv&tier=VIP&ownerId="+uid("employee"),"actualAdmin",null,null);
        assertEquals(200,filtered.statusCode());assertTrue(filtered.body().contains("Other local"));assertFalse(filtered.body().contains("13800000000"));
        var detail=call(200,"GET",path,"actualAdmin",null,null);
        assertEquals("13800000000",detail.at("/customer/phone").asText());assertEquals(1,detail.path("entries").size());assertEquals(1,detail.path("progress").size());
        assertEquals("Buyer",call(200,"GET","/customers/"+second,"actualAdmin",null,null).at("/customer/contacts/0/name").asText());
        for(String flag:List.of("canEditProfile","canAppendProgress","canProposeEntry"))assertFalse(detail.path(flag).asBoolean(),flag);
        for(String field:List.of("editableFields","editableEntryIds","editableContactIds"))assertEquals(0,detail.path(field).size(),field);
        assertFalse(detail.has("memberValue"));assertFalse(detail.path("canReadMemberHistory").asBoolean());
        assertEquals(1,call(200,"GET",path+"/progress","actualAdmin",null,null).size());
        assertEquals("Customer followup evidence",send("GET","/attachments/"+file,"actualAdmin",null,null).body());
        assertEquals(id,call(200,"GET","/customers/external/mall-1","actualAdmin",null,null).path("id").asText());
        call(404,"GET","/customers/"+foreign,"actualAdmin",null,null);
        call(404,"GET","/customers/"+foreign+"/progress","actualAdmin",null,null);
        call(404,"GET","/customers/external/foreign-only","actualAdmin",null,null);
        call(403,"PUT",path,"actualAdmin",Map.of("version",2,"name","Changed"),null);
        call(403,"POST",path+"/progress","actualAdmin",Map.of("stage","Unauthorized"),"no-write");
        call(403,"POST",path+"/entries","actualAdmin",Map.of("version",0,"title","No","content","No"),null);
        call(403,"PUT",path+"/grants/"+uid("employee"),"actualAdmin",Map.of("version",2,"resources",List.of("field:name")),null);
        call(403,"PUT",path+"/service-team","actualAdmin",Map.of("version",0,"leadId",uid("employee"),"founderId",uid("admin"),"reason","No"),"no-assign");
        call(404,"POST",path+"/change-requests","actualAdmin",profileRequest(2,Map.of("name","No")),"no-proposal");
        var assigned=call(200,"GET","/customers","employee",null,null);
        assertEquals(1,assigned.path("total").asInt());
        assertEquals(second,assigned.at("/items/0/id").asText());
        assertFalse(call(200,"GET","/customers/"+second,"employee",null,null).path("customer").has("contacts"));
        call(404,"GET","/customers/"+second+"/tasks","employee",null,null);
        call(404,"GET",path,"employee",null,null);
        call(400,"GET","/customers?limit=0","actualAdmin",null,null);
    }

    @Test void administratorReadPrivilegeUsesCurrentRoleAndExistingEmployeeGrants() throws Exception {
        String id=create().path("id").asText(),path="/customers/"+id,file=upload("admin");
        call(201,"POST",path+"/progress","admin",Map.of("stage","Visited","attachmentIds",List.of(file)),"role-file");
        call(200,"GET",path,"actualAdmin",null,null);
        try {
            db.update("UPDATE users SET role='EMPLOYEE' WHERE id=?",uid("actualAdmin"));
            assertEquals(0,call(200,"GET","/customers","actualAdmin",null,null).path("total").asInt());
            call(404,"GET",path,"actualAdmin",null,null);
            assertEquals(404,send("GET","/attachments/"+file,"actualAdmin",null,null).statusCode());
            assertFalse(send("GET","/customers/export?format=csv","actualAdmin",null,null).body().contains("13800000000"));
            call(200,"PUT",path+"/grants/"+uid("actualAdmin"),"admin",Map.of("version",1,"resources",List.of("field:name")),null);
            var limited=call(200,"GET",path,"actualAdmin",null,null);
            assertEquals(Set.of("id","name"),json.convertValue(limited.path("customer"),Map.class).keySet());
            assertEquals(0,limited.path("progress").size());
        } finally { db.update("UPDATE users SET role='ADMIN' WHERE id=?",uid("actualAdmin")); }
    }

    @Test void customerTasksIntersectCurrentGrantAndTaskScopeWithoutNameMatching() throws Exception {
        String id=create().path("id").asText(),path="/customers/"+id, labels=path+"/task-labels";
        String foreign=call(201,"POST","/customers","otherAdmin",customerBody(),null).path("id").asText();
        List<String> tags=new ArrayList<>();
        for(int i=0;i<3;i++)tags.add(call(200,"POST","/task-labels","admin",
            Map.of("category","类别"+i,"name","同名","color","#123456"),null).path("id").asText());
        var bind=Map.of("bound",true,"version",1);
        call(403,"PUT",labels+"/"+tags.get(0),"employee",bind,null);
        call(404,"PUT","/customers/"+foreign+"/task-labels/"+tags.get(0),"admin",bind,null);
        for(String tag:tags.subList(0,2))call(200,"PUT",labels+"/"+tag,"admin",bind,null);
        call(409,"PUT",labels+"/"+tags.getFirst(),"admin",bind,null);
        call(200,"PUT","/task-labels/"+tags.getFirst(),"admin",
            Map.of("category","改名","name","新名称","color","#123456","status","ACTIVE","version",2),null);
        var tasks=new ArrayList<String>();
        for(int i=0;i<3;i++){
            String task=Db.id(),person=uid(i==1?"colleague":"employee");tasks.add(task);
            db.update("INSERT INTO tasks(id,company_id,owner_id,issuer_id,title,deadline,body) VALUES (?,?,?,?,?,now(),'{}')",task,company,person,uid("admin"),"task-"+i);
            db.update("INSERT INTO task_participants(company_id,task_id,user_id) VALUES (?,?,?)",company,task,person);
            for(String tag:i==0?tags.subList(0,2):List.of(tags.get(i)))db.update("INSERT INTO task_label_links(company_id,task_id,label_id) VALUES (?,?,?)",company,task,tag);
        }
        call(404,"GET",path+"/tasks","employee",null,null);
        call(404,"GET",path+"/tasks","otherAdmin",null,null);
        var grant=call(201,"POST",path+"/sharing","admin",Map.of("version",1,"recipientId",uid("employee"),"resources",List.of("field:name"),"startsAt",Instant.now().minusSeconds(600).toString(),"reason","授权"),"tasks-window");
        var employee=call(200,"GET",path+"/tasks?limit=1","employee",null,null);
        assertEquals(1,employee.path("total").asInt());
        assertEquals(tasks.getFirst(),employee.at("/items/0/id").asText());
        assertEquals("employee",employee.at("/items/0/ownerName").asText());
        assertFalse(employee.at("/items/0").has("body"));assertTrue(employee.path("nextCursor").isNull());
        assertEquals(2,call(200,"GET",path+"/tasks?limit=1","admin",null,null).path("total").asInt());
        call(400,"GET",path+"/tasks?limit=0","admin",null,null);
        db.update("UPDATE customer_share_windows SET ends_at=now()-interval '1 second' WHERE id=?",grant.path("id").asText());
        call(404,"GET",path+"/tasks","employee",null,null);
        call(200,"PUT",labels+"/"+tags.get(1),"admin",Map.of("bound",false,"version",2),null);
        assertEquals(1,call(200,"GET",path+"/tasks","admin",null,null).path("total").asInt());
    }
    @Test void reviewAppliesOnlyAuthorizedChangesAndNotifiesFounders() throws Exception {
        String id=call(201,"POST","/customers","admin",Map.of(
            "kind","INDIVIDUAL","name","Private Display Name","phone","13812345678","wechat","old-wx","tier","VIP"),"review-customer").path("id").asText();
        String path="/customers/"+id, changes=path+"/change-requests";
        db.update("INSERT INTO reporting_relations(company_id,employee_id,manager_id) VALUES (?,?,?)",company,uid("employee"),uid("actualAdmin"));
        configureLead(id,"field:wechat");
        call(200,"PUT",path+"/grants/"+uid("employee"),"admin",Map.of("version",1,"resources",List.of("field:name","field:wechat")),null);
        assertEquals(0,call(200,"GET","/customers?search=13812345678","employee",null,null).path("total").asInt());
        assertEquals(0,call(200,"GET","/customers?tier=VIP","employee",null,null).path("total").asInt());
        assertEquals(1,call(200,"GET","/customers?search=Private&limit=1","employee",null,null).path("total").asInt());
        call(403,"PUT",path,"employee",Map.of("version",2,"wechat","new-wx"),null);
        for(String field:List.of("phone","status"))
            call(403,"POST",changes,"employee",profileRequest(2,Map.of(field,"unapproved")),"reject-"+field);
        var body=profileRequest(2,Map.of("wechat","new-wx"));
        var receipt=call(202,"POST",changes,"employee",body,"review-submit");
        assertEquals(receipt,call(202,"POST",changes,"employee",body,"review-submit"));
        String review=receipt.path("reviewId").asText(), reviewPath="/reviews/"+review;
        assertFalse(call(200,"GET",path,"colleague",null,null).path("customer").has("phone"));
        call(403,"GET",reviewPath,"actualAdmin",null,null);
        var assigned=call(200,"GET","/reviews?customerQueue=assigned&limit=1","colleague",null,null);
        assertEquals(review,assigned.path("items").get(0).path("id").asText());
        var diff=call(200,"GET",reviewPath,"colleague",null,null);
        assertEquals("old-wx",diff.path("before_value").path("changes").path("wechat").asText());
        assertEquals("new-wx",diff.path("candidate").path("changes").path("wechat").asText());
        assertEquals("客户 #"+id,diff.path("before_value").path("customerVisibleName").asText());
        assertFalse(diff.toString().contains("Private Display Name"));
        assertFalse(diff.toString().contains("13812345678"));
        assertEquals("old-wx",call(200,"GET",path,"employee",null,null).path("customer").path("wechat").asText());
        var approve=Map.of("approve",true,"expectedVersion",2);
        call(403,"POST",reviewPath+"/decision","employee",approve,null);
        call(400,"POST",reviewPath+"/decision","colleague",Map.of("approve",false,"expectedVersion",2,"reason",""),null);
        assertEquals("APPROVED",call(200,"POST",reviewPath+"/decision","colleague",approve,null).path("status").asText());
        var applied=call(200,"GET",path,"employee",null,null);
        assertEquals("new-wx",applied.path("customer").path("wechat").asText());
        assertEquals(3,applied.path("expectedVersion").asInt());
        assertEquals(1,db.count("SELECT count(*) FROM audit_records WHERE company_id=? AND type='CUSTOMER_CHANGE_APPROVED' AND object_id=? AND actor_id=?",company,id,uid("colleague")));
        assertEquals(2,db.count("SELECT count(*) FROM outbox_events WHERE company_id=? AND type='CUSTOMER_CHANGE_APPROVED' AND object_id=? AND recipient_id IN (?,?)",company,id,uid("admin"),uid("secondFounder")));
        assertEquals(1,db.count("SELECT count(*) FROM outbox_events WHERE company_id=? AND type='REVIEW_APPROVED' AND object_id=? AND recipient_id=?",company,review,uid("employee")));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans={true,false})
    void contactReviewOnlyReturnsChangedFieldsToManager(boolean individualGrant) throws Exception {
        var first=Map.of("name","Private First","role","Buyer","phone","13812345678");
        var second=Map.<String,Object>of("name","Private Second","email","private@example.test","wechat","private-wechat","isPrimary",true);
        var created=call(201,"POST","/customers","admin",Map.of(
            "kind","ENTERPRISE","name","Review contacts","contacts",List.of(first,second)),null);
        String path="/customers/"+created.path("id").asText();
        String firstId=created.path("contacts").get(0).path("id").asText();
        String secondId=created.path("contacts").get(1).path("id").asText();
        configureLead(created.path("id").asText(),individualGrant?"contact:"+firstId:"field:contacts");
        call(200,"PUT",path+"/grants/"+uid("employee"),"admin",Map.of("version",1,
            "resources",List.of("field:name",individualGrant?"contact:"+firstId:"field:contacts")),null);
        assertFalse(call(200,"GET",path,"colleague",null,null).path("customer").has("name"));
        var changed=new LinkedHashMap<>(first);
        changed.put("id",firstId);
        changed.put("role","Director");
        var unchanged=new LinkedHashMap<>(second);
        unchanged.put("id",secondId);
        if(individualGrant)call(403,"POST",path+"/change-requests","employee",
            profileRequest(2,Map.of("contacts",List.of(Map.of("id",secondId,"role","Director")))),"hidden-contact");
        if(individualGrant)call(400,"POST",path+"/change-requests","employee",
            profileRequest(2,Map.of("contacts",List.of(Map.of("id",firstId,"isPrimary",true)))),"two-primary-contacts");
        var request=profileRequest(2,Map.of("contacts",individualGrant?List.of(Map.of("id",firstId,"role","Director")):List.of(changed,unchanged)));
        var receipt=call(202,"POST",path+"/change-requests","employee",request,"contact-review-"+firstId);
        String review="/reviews/"+receipt.path("reviewId").asText();
        var pending=call(200,"GET",review,"colleague",null,null);
        if(individualGrant){
            db.update("INSERT INTO customer_entry_grants(company_id,customer_id,recipient_id,resource,granted_by) VALUES (?,?,?,'field:contacts',?)",
                company,created.path("id").asText(),uid("employee"),uid("admin"));
        }else{
            db.update("UPDATE customer_entry_grants SET resource=? WHERE customer_id=? AND recipient_id=? AND resource='field:contacts'",
                "contact:"+firstId,created.path("id").asText(),uid("employee"));
            call(403,"POST",review+"/decision","colleague",Map.of("approve",true,"expectedVersion",2),null);
            db.update("UPDATE customer_entry_grants SET resource='field:contacts' WHERE customer_id=? AND recipient_id=? AND resource=?",
                created.path("id").asText(),uid("employee"),"contact:"+firstId);
        }
        var decided=call(200,"POST",review+"/decision","colleague",Map.of("approve",true,"expectedVersion",2),null);
        for(var response:List.of(pending,decided)){
            assertEquals(json.valueToTree(List.of(Map.of("id",firstId,"role","Buyer"))),
                response.path("before_value").path("changes").path("contacts"));
            assertEquals(json.valueToTree(List.of(Map.of("id",firstId,"role","Director"))),
                response.path("candidate").path("changes").path("contacts"));
        }
        var applied=call(200,"GET",path,"admin",null,null).path("customer").path("contacts");
        assertEquals("Director",applied.get(0).path("role").asText());
        assertEquals("13812345678",applied.get(0).path("phone").asText());
        assertEquals("private@example.test",applied.get(1).path("email").asText());
    }

    @Test void staleReviewCanBeWithdrawnAndApprovedNewEntryIsShared() throws Exception {
        String id=create().path("id").asText(),path="/customers/"+id,changes=path+"/change-requests";
        configureLead(id,"field:wechat");
        var grant=path+"/grants/"+uid("employee");
        call(200,"PUT",grant,"admin",Map.of("version",1,"resources",List.of("field:wechat")),null);
        String stale=call(202,"POST",changes,"employee",profileRequest(2,Map.of("wechat","draft")),"review-stale").path("reviewId").asText();
        call(200,"PUT",grant,"admin",Map.of("version",2,"resources",List.of("field:wechat","field:name")),null);
        var error=call(409,"POST","/reviews/"+stale+"/decision","colleague",Map.of("approve",true,"expectedVersion",2),null);
        assertTrue(error.toString().contains("VERSION_CONFLICT"));
        assertEquals("SUPERSEDED",call(200,"POST","/reviews/"+stale+"/withdraw-customer","employee",Map.of(),null).path("status").asText());
        var body=Map.of("changeType","ENTRY_CREATE","expectedVersion",3,"reason","补充偏好","changes",Map.of("title","沟通偏好","content","上午联络"));
        String review=call(202,"POST",changes,"employee",body,"review-entry").path("reviewId").asText();
        call(403,"POST","/reviews/"+review+"/decision","colleague",Map.of("approve",true,"expectedVersion",3),null);
        call(200,"POST","/reviews/"+review+"/decision","secondFounder",Map.of("approve",true,"expectedVersion",3),null);
        var detail=call(200,"GET",path,"employee",null,null);
        assertEquals("沟通偏好",detail.path("entries").get(0).path("title").asText());
        assertEquals(4,detail.path("expectedVersion").asInt());
    }

    void configureLead(String id,String scope)throws Exception{
        db.update("INSERT INTO customer_entry_grants(company_id,customer_id,recipient_id,resource,granted_by) VALUES (?,?,?,?,?)",company,id,uid("colleague"),scope,uid("admin"));
        call(200,"PUT","/customers/"+id+"/service-team","admin",team("colleague","secondFounder",0),"team-"+id);
    }
    Map<String,Object> team(String lead,String founder,int version){
        return Map.of("leadId",uid(lead),"founderId",uid(founder),"reason","调整客户服务分工","version",version);
    }
    @Test void readRequestRequiresFounderAndNeverGrantsWrites()throws Exception{
        String id=create().path("id").asText(),path="/customers/"+id,access=path+"/access-requests";
        var now=OffsetDateTime.now(ZoneOffset.UTC);
        call(200,"PUT",path+"/service-team","admin",team("colleague","secondFounder",0),"access-team");
        var grant=Map.of("version",1,"recipientId",uid("colleague"),"startsAt",now.minusMinutes(1).toString(),
            "endsAt",now.plusDays(2).toString(),"resources",List.of("field:phone"),"delegable",true,"reason","客户回访");
        assertEquals("DELEGATION_DISABLED",call(400,"POST",path+"/sharing","admin",grant,"delegate-phone").path("code").asText());
        var direct=new LinkedHashMap<String,Object>(grant);direct.remove("delegable");
        call(201,"POST",path+"/sharing","admin",direct,"direct-phone");
        var body=Map.of("resources",List.of("field:phone"),"endsAt",now.plusDays(1).toString(),"reason","回访电话");
        call(400,"POST",access,"employee",Map.of("resources",List.of(),"reason","联系"),"empty-scope");
        call(400,"POST",access,"employee",Map.of("resources",List.of("field:phone"),"reason",""),"empty-purpose");
        call(400,"POST",access,"employee",Map.of("resources",List.of("contact:unknown"),"reason","联系"),"invalid-contact");
        call(403,"POST",access,"pending",body,"pending-account");
        var receipt=call(202,"POST",access,"employee",body,"request-phone");
        assertEquals(receipt,call(202,"POST",access,"employee",body,"request-phone"));
        call(409,"POST",access,"employee",body,"second-request");
        String rp="/reviews/"+receipt.path("reviewId").asText();
        var pending=call(200,"GET",rp,"secondFounder",null,null);
        assertEquals(uid("secondFounder"),pending.path("reviewer_id").asText());
        assertEquals(json.valueToTree(List.of("field:phone")),pending.path("candidate").path("requestedResources"));
        assertFalse(pending.toString().contains("13800000000"));
        var decision=Map.of("approve",true,"expectedVersion",2);
        call(403,"POST",rp+"/decision","employee",decision,null);
        call(403,"POST",rp+"/decision","colleague",decision,null);
        call(200,"POST",rp+"/decision","secondFounder",decision,null);
        var detail=call(200,"GET",path,"employee",null,null);
        assertFalse(detail.path("canEditProfile").asBoolean(true));
        assertTrue(call(200,"GET",path,"secondFounder",null,null).path("canEditProfile").asBoolean());
        assertFalse(detail.path("canAppendProgress").asBoolean(true));
        assertFalse(detail.path("canProposeEntry").asBoolean(true));
        assertTrue(detail.path("customer").has("phone"));assertFalse(detail.path("customer").has("email"));
        assertFalse(detail.path("nextAccessChangeAt").isNull());
        call(403,"POST",path+"/progress","employee",Map.of("stage","回访"),"cannot-write");
        call(403,"POST",path+"/change-requests","employee",profileRequest(3,Map.of("phone","13912345678")),"cannot-edit");
        var longRequest=call(202,"POST",access,"employee",Map.of("resources",List.of("field:phone"),"reason","长期回访"),"request-forever");
        assertEquals(uid("secondFounder"),call(200,"GET","/reviews/"+longRequest.path("reviewId").asText(),"employee",null,null).path("reviewer_id").asText());
        db.update("UPDATE customer_share_windows SET starts_at=now()-interval '2 days',ends_at=now()-interval '1 day' WHERE customer_id=? AND source_request IS NOT NULL",id);
        call(404,"GET",path,"employee",null,null);
        assertEquals(0,call(200,"GET","/customers","employee",null,null).path("total").asInt());
        assertEquals(1,call(200,"GET","/customers/discovery","employee",null,null).path("total").asInt());
    }
    @Test void discoveryIsNameOnlyAndTeamConfigurationRestoresOriginalRequest()throws Exception{
        String id=create().path("id").asText(),path="/customers/"+id;
        call(201,"POST","/customers","otherAdmin",customerBody(),null);
        var page=call(200,"GET","/customers/discovery","employee",null,null);
        assertEquals(1,page.path("total").asInt());
        assertEquals(json.valueToTree(Map.of("id",id,"name","张三")),page.path("items").get(0));
        for(String term:List.of("13800000000","mall-1","%25","_"))
            assertEquals(0,call(200,"GET","/customers/discovery?search="+term,"employee",null,null).path("total").asInt());
        call(403,"GET","/customers/discovery","pending",null,null);
        call(404,"GET",path,"employee",null,null);
        call(403,"PUT",path+"/service-team","employee",team("colleague","admin",0),"forbidden-team");
        call(400,"PUT",path+"/service-team","admin",team("colleague","otherAdmin",0),"foreign-team");
        call(200,"PUT",path+"/grants/"+uid("employee"),"admin",Map.of("version",1,"resources",List.of("field:wechat")),null);
        String review=call(202,"POST",path+"/change-requests","employee",profileRequest(2,Map.of("wechat","protected-value")),"submit-unassigned").path("reviewId").asText();
        String rp="/reviews/"+review;
        assertFalse(call(200,"GET",rp,"employee",null,null).path("reviewer_configured").asBoolean());
        String key="team-config-"+id;
        var body=team("employee","secondFounder",0);
        var saved=call(200,"PUT",path+"/service-team","admin",body,key);
        assertEquals(saved,call(200,"PUT",path+"/service-team","admin",body,key));
        assertEquals(uid("secondFounder"),call(200,"GET",rp,"employee",null,null).path("reviewer_id").asText());
        assertEquals(1,db.count("SELECT count(*) FROM review_steps WHERE request_id=? AND state='PENDING'",review));
        assertEquals(1,db.count("SELECT count(*) FROM review_steps WHERE request_id=? AND recovery_source='CONFIGURATION' AND recovery_actor=?",review,uid("admin")));
        assertEquals(1,db.count("SELECT count(*) FROM outbox_events WHERE object_id=? AND type='REVIEW_REASSIGNED'",review));
        var pool=Executors.newFixedThreadPool(2);
        try{
            var gate=new CountDownLatch(1);
            var tasks=new ArrayList<Future<Integer>>();
            for(String who:List.of("admin","secondFounder"))
                tasks.add(pool.submit(()->{gate.await();return send("PUT",path+"/service-team",who,team("employee","admin",1),"team-race-"+id).statusCode();}));
            gate.countDown();var statuses=new ArrayList<Integer>();
            for(var f:tasks)statuses.add(f.get());Collections.sort(statuses);assertEquals(List.of(200,409),statuses);
        }finally{pool.shutdownNow();}
        call(403,"POST",rp+"/decision","secondFounder",Map.of("approve",true,"expectedVersion",2),null);
        call(200,"PUT",path+"/grants/"+uid("employee"),"admin",Map.of("version",2,"resources",List.of()),null);
        var hidden=call(200,"GET",rp,"employee",null,null);
        assertFalse(hidden.toString().contains("protected-value"));assertFalse(hidden.toString().contains("客户确认更新"));
    }

    @Test void lockedRequestRecoversOnceWithoutApplyingOrLeakingTheCandidate() throws Exception {
        String customer=create().path("id").asText(), path="/customers/"+customer;
        var body=Map.of("resources",List.of("field:phone"),"reason","需要联系客户");
        String id=call(202,"POST",path+"/access-requests","employee",body,"locked-access").path("reviewId").asText();
        long alerts=db.count("SELECT count(*) FROM outbox_events WHERE object_id=? AND type='REVIEW_UNASSIGNED'",id);
        assertTrue(alerts>0);
        var incidents=call(200,"GET","/reviews/routing-incidents","actualAdmin",null,null);
        assertEquals(id,incidents.at("/items/0/id").asText());
        assertFalse(incidents.at("/items/0").has("candidate"));
        for (String who:List.of("admin","employee"))
            call(403,"GET","/reviews/routing-incidents",who,null,null);

        var pool=Executors.newSingleThreadExecutor();
        var locked=new CountDownLatch(1);
        var release=new CountDownLatch(1);
        try {
            var holding=pool.submit(()->new org.springframework.transaction.support.TransactionTemplate(transactionManager)
                .executeWithoutResult(tx->{
                    db.one("SELECT id FROM review_requests WHERE id=? FOR UPDATE",id);
                    locked.countDown();
                    try { assertTrue(release.await(15,TimeUnit.SECONDS)); }
                    catch (InterruptedException e) { throw new AssertionError(e); }
                }));
            assertTrue(locked.await(5,TimeUnit.SECONDS));
            call(200,"PUT",path+"/service-team","admin",team("employee","secondFounder",0),"team-locked");
            routing.retryDue();
            assertEquals(0,db.count("SELECT count(*) FROM review_steps WHERE request_id=?",id));
            release.countDown();
            holding.get(5,TimeUnit.SECONDS);
        } finally { release.countDown(); pool.shutdownNow(); }
        routing.retryDue();
        db.update("UPDATE review_requests SET routing_checked_at=NULL WHERE id=?",id);
        routing.retryDue();
        var review=call(200,"GET","/reviews/"+id,"employee",null,null);
        assertEquals("PENDING",review.path("status").asText());
        assertEquals(uid("secondFounder"),review.path("reviewer_id").asText());
        assertFalse(review.has("routing_checked_at"));
        assertEquals(1,db.count("SELECT count(*) FROM review_steps WHERE request_id=? AND state='PENDING' AND recovery_source='SCHEDULED' AND recovery_actor IS NULL",id));
        assertEquals(1,db.count("SELECT count(*) FROM review_routing_incidents WHERE request_id=? AND resolved_at IS NOT NULL",id));
        assertEquals(alerts,db.count("SELECT count(*) FROM outbox_events WHERE object_id=? AND type='REVIEW_UNASSIGNED'",id));
        assertEquals(1,db.count("SELECT count(*) FROM outbox_events WHERE object_id=? AND type='REVIEW_REASSIGNED'",id));
        call(404,"GET",path,"employee",null,null);
    }

    private static Map<String,Object> profileRequest(int version,Map<String,Object> fields) {
        return Map.of("changeType","PROFILE","expectedVersion",version,"reason","客户确认更新","changes",fields);
    }
    String upload(String who) throws Exception {
        String boundary="customer-"+Db.id();
        var request=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/attachments"))
            .header("Authorization","Bearer "+tokens.get(who))
            .header("Content-Type","multipart/form-data; boundary="+boundary)
            .POST(HttpRequest.BodyPublishers.ofString("--"+boundary+"\r\nContent-Disposition: form-data; name=\"file\"; filename=\"followup.txt\"\r\nContent-Type: text/plain\r\n\r\nCustomer followup evidence\r\n--"+boundary+"--\r\n")).build();
        var response=http.send(request,HttpResponse.BodyHandlers.ofString());
        assertEquals(200,response.statusCode(),response.body());
        return json.readTree(response.body()).path("id").asText();
    }
    Map<String,Object> customerBody(){return new LinkedHashMap<>(Map.of("kind","INDIVIDUAL","name","张三","phone","13800000000","externalId","mall-1"));}
    JsonNode create()throws Exception{return call(201,"POST","/customers","admin",customerBody(),null);}
    JsonNode previewFile(int status,String who,String contents)throws Exception{
        String boundary="customer-csv-boundary";
        var request=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/customers/imports/preview"))
            .header("Authorization","Bearer "+tokens.get(who)).header("Content-Type","multipart/form-data; boundary="+boundary)
            .POST(HttpRequest.BodyPublishers.ofString("--"+boundary+"\r\nContent-Disposition: form-data; name=\"file\"; filename=\"customers.csv\"\r\nContent-Type: text/csv\r\n\r\n"+contents+"\r\n--"+boundary+"--\r\n")).build();
        var response=http.send(request,HttpResponse.BodyHandlers.ofString());assertEquals(status,response.statusCode(),response.body());return json.readTree(response.body());
    }
    @Test void importPreviewConfirmReplayAndFieldScopedExport()throws Exception{
        var existing=create();
        String file="客户名称,客户类型,联系电话,联系邮箱,客户来源,客户等级,生命周期,企业规模\n张三,个人,13800000000,,,,,\n新客户,企业,01012345678,,线上商城,vip客户,线索,中型\n,个人,,,,,,\n";
        previewFile(403,"employee",file);
        var preview=previewFile(200,"admin",file);String id=preview.path("id").asText();
        assertEquals(1,preview.path("ready").asInt());assertEquals(1,preview.path("invalid").asInt());assertEquals(1,preview.path("duplicate").asInt());
        assertEquals(1,db.count("SELECT count(*) FROM customers WHERE company_id=?",company));
        call(400,"POST","/customers/imports/"+id+"/confirm","admin",Map.of("skipInvalid",false),"import-no-skip");
        call(404,"POST","/customers/imports/"+id+"/confirm","secondFounder",Map.of("skipInvalid",true),"import-other");
        var receipt=call(200,"POST","/customers/imports/"+id+"/confirm","admin",Map.of("skipInvalid",true),"import-confirm");
        assertEquals(1,receipt.path("imported").asInt());
        assertEquals(receipt,call(200,"POST","/customers/imports/"+id+"/confirm","admin",Map.of("skipInvalid",true),"import-again"));
        assertEquals(2,db.count("SELECT count(*) FROM customers WHERE company_id=?",company));
        String customerId=existing.path("id").asText();
        call(200,"PUT","/customers/"+customerId+"/grants/"+uid("employee"),"admin",Map.of("version",1,"resources",List.of("field:name")),null);
        var export=send("GET","/customers/export?format=csv","employee",null,null);
        assertEquals(200,export.statusCode());assertTrue(export.body().contains("张三"));assertFalse(export.body().contains("13800000000"));assertFalse(export.body().contains("新客户"));
        assertEquals("no-store",export.headers().firstValue("Cache-Control").orElseThrow());
        var xlsx=http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/customers/export?kind=ENTERPRISE"))
            .header("Authorization","Bearer "+tokens.get("admin")).GET().build(),HttpResponse.BodyHandlers.ofByteArray());
        assertEquals(200,xlsx.statusCode());
        var rows=cn.workpanel.shared.application.SpreadsheetFiles.read("export.xlsx",xlsx.body());
        assertEquals(2,rows.size());assertEquals("01012345678",rows.get(1).get(2));
        assertEquals("MALL",rows.get(1).get(6));assertEquals("VIP客户",rows.get(1).get(7));
        assertEquals("LEAD",rows.get(1).get(8));assertEquals("MEDIUM",rows.get(1).get(14));
    }
    @Test void importExpiryRecheckAndConcurrentConfirmation()throws Exception{
        var preview=previewFile(200,"admin","客户名称\n并发客户\n");String id=preview.path("id").asText();
        var pool=Executors.newFixedThreadPool(2);
        try{
            var a=pool.submit(()->call(200,"POST","/customers/imports/"+id+"/confirm","admin",Map.of("skipInvalid",false),"import-a"));
            var b=pool.submit(()->call(200,"POST","/customers/imports/"+id+"/confirm","admin",Map.of("skipInvalid",false),"import-b"));
            assertEquals(a.get(),b.get());assertEquals(1,db.count("SELECT count(*) FROM customers WHERE company_id=?",company));
        }finally{pool.shutdownNow();}
        String expired=previewFile(200,"admin","客户名称\n过期客户\n").path("id").asText();
        db.update("UPDATE customer_import_batches SET expires_at=now()-interval '1 second' WHERE id=?",expired);
        call(409,"POST","/customers/imports/"+expired+"/confirm","admin",Map.of("skipInvalid",false),"expired");
        String batch=previewFile(200,"admin","客户名称\n新建重复\n").path("id").asText();
        call(201,"POST","/customers","admin",Map.of("kind","INDIVIDUAL","name","新建重复"),null);
        assertEquals(1,call(200,"POST","/customers/imports/"+batch+"/confirm","admin",Map.of("skipInvalid",false),"recheck").path("duplicate").asInt());
    }
    Map<String,Object> benefitBody(String from,String to,Integer max) {
        var body=new LinkedHashMap<String,Object>(Map.of("kind","ANNUAL_CARD","name","2026演出年卡","validFrom",from,"validTo",to));
        if(max!=null)body.put("maxUses",max);return body;
    }
    @Test void customerCrudExternalLookupAndAdminScope()throws Exception{
        var created=create();
        assertEquals("cus_",created.get("id").asText().substring(0,4));
        assertEquals(1,created.get("version").asInt());
        var byExternal=call(200,"GET","/customers/external/mall-1","admin",null,null);
        assertEquals(created.get("id"),byExternal.get("id"));
        var detail=call(200,"GET","/customers/"+created.get("id").asText(),"admin",null,null);
        assertEquals("张三",detail.get("customer").get("name").asText());assertTrue(detail.get("membership").isNull());
        var changed=customerBody();changed.put("name","李四");changed.put("version",1);
        var updated=call(200,"PUT","/customers/"+created.get("id").asText(),"admin",changed,null);
        assertEquals("李四",updated.get("name").asText());assertEquals(2,updated.get("version").asInt());
        call(409,"PUT","/customers/"+created.get("id").asText(),"admin",changed,null);
        assertEquals(0,call(200,"GET","/customers","employee",null,null).path("total").asInt());
        call(403,"POST","/customers","actualAdmin",customerBody(),null);
        call(403,"GET","/customers","pending",null,null);
        call(404,"GET","/customers/"+created.get("id").asText(),"otherAdmin",null,null);
        var duplicate=customerBody();duplicate.put("name","重复");
        call(409,"POST","/customers","admin",duplicate,null);
    }
    @Test void membershipBenefitAndIdempotentRedemption()throws Exception{
        var customer=create();String id=customer.get("id").asText();
        var member=new LinkedHashMap<String,Object>(Map.of("mallMemberId","member-1","level","金卡","version",0));
        var saved=call(200,"PUT","/customers/"+id+"/membership","admin",member,null);
        assertEquals("member-1",saved.get("mallMemberId").asText());
        member.put("version",1);member.put("level","黑卡");
        assertEquals("黑卡",call(200,"PUT","/customers/"+id+"/membership","admin",member,null).get("level").asText());
        var benefit=call(201,"POST","/customers/"+id+"/benefits","admin",benefitBody("2020-01-01","2100-12-31",2),null);
        String benefitId=benefit.get("id").asText();
        String path="/customers/"+id+"/benefits/"+benefitId+"/redemptions";
        var first=call(201,"POST",path,"admin",Map.of("note","入场"),"redeem-1");
        assertEquals(1,first.get("used").asInt());assertEquals(1,first.get("remaining").asInt());
        var second=call(201,"POST",path,"admin",Map.of(),"redeem-2");
        assertEquals(2,second.get("used").asInt());assertEquals(0,second.get("remaining").asInt());
        assertEquals(first,call(201,"POST",path,"admin",Map.of("note","重试"),"redeem-1"));
        call(409,"POST",path,"admin",Map.of(),"redeem-3");
        call(400,"POST",path,"admin",Map.of(),null);
        call(404,"POST",path,"otherAdmin",Map.of(),"redeem-1");
        var another=call(201,"POST","/customers","admin",Map.of("kind","INDIVIDUAL","name","另一客户"),null);
        call(404,"POST","/customers/"+another.get("id").asText()+"/benefits/"+benefitId+"/redemptions",
            "admin",Map.of(),"redeem-1");
        var history=call(200,"GET",path,"admin",null,null);
        assertEquals(2,history.size());
        assertFalse(history.get(0).has("used"));
        assertEquals(2,db.count("SELECT count(*) FROM audit_records WHERE company_id=? AND type='CUSTOMER_BENEFIT_REDEEMED' AND object_id=?",
            company,benefitId));
    }
    @Test void expiredDisabledAndArchivedBenefitsCannotRedeem()throws Exception{
        var customer=create();String id=customer.get("id").asText();
        var expired=call(201,"POST","/customers/"+id+"/benefits","admin",benefitBody("2000-01-01","2000-12-31",null),null);
        call(409,"POST","/customers/"+id+"/benefits/"+expired.get("id").asText()+"/redemptions","admin",Map.of(),"expired");
        var benefit=call(201,"POST","/customers/"+id+"/benefits","admin",benefitBody("2020-01-01","2100-12-31",null),null);
        String benefitId=benefit.get("id").asText();
        String path="/customers/"+id+"/benefits/"+benefitId+"/redemptions";
        var receipt=call(201,"POST",path,"admin",Map.of(),"original");
        assertTrue(receipt.get("remaining").isNull());
        db.update("UPDATE customer_benefits SET valid_from='2000-01-01',valid_to='2000-12-31' WHERE id=?",benefitId);
        assertEquals(receipt,call(201,"POST",path,"admin",Map.of(),"original"));
        db.update("UPDATE customer_benefits SET status='DISABLED' WHERE id=?",benefitId);
        call(409,"POST",path,"admin",Map.of(),"disabled");
        assertEquals(receipt,call(201,"POST",path,"admin",Map.of(),"original"));
        var archived=customerBody();archived.put("status","ARCHIVED");archived.put("version",1);
        call(200,"PUT","/customers/"+id,"admin",archived,null);
        call(409,"POST",path,"admin",Map.of(),"archived");
        assertEquals(receipt,call(201,"POST",path,"admin",Map.of(),"original"));
        call(400,"POST","/customers/"+id+"/benefits","admin",benefitBody("2026-12-31","2026-01-01",null),null);
    }
    @Test void simultaneousRetryReturnsOneReceiptAndOnlyConsumesOneUse()throws Exception{
        String customerId=create().get("id").asText();
        String prefix="/customers/"+customerId+"/benefits";
        var benefit=call(201,"POST",prefix,"admin",benefitBody("2020-01-01","2100-12-31",1),null);
        String path=prefix+"/"+benefit.get("id").asText()+"/redemptions";
        var start=new CyclicBarrier(2);
        Callable<JsonNode> attempt=()->{
            start.await(5,TimeUnit.SECONDS);
            return call(201,"POST",path,"admin",Map.of(),"same-key");
        };
        try(var requests=Executors.newVirtualThreadPerTaskExecutor()) {
            var first=requests.submit(attempt);
            var second=requests.submit(attempt);
            var receipt=first.get(25,TimeUnit.SECONDS);
            assertEquals(receipt,second.get(25,TimeUnit.SECONDS));
            assertEquals(1,receipt.get("used").asInt());
            assertEquals(0,receipt.get("remaining").asInt());
        }
        assertEquals(1,call(200,"GET",path,"admin",null,null).size());
        call(409,"POST",path,"admin",Map.of(),"new-key");
    }
    @Test void c02EmployeePngFollowupIsIdempotentAndCanBeReadBackWithoutLeakingIt() throws Exception {
        String customer=create().path("id").asText(),path="/customers/"+customer;
        call(201,"POST",path+"/sharing","admin",Map.of("version",1,"recipientId",uid("employee"),
            "startsAt",OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(1).toString(),
            "resources",List.of("field:name","collection:progress"),"reason","C02跟进验收"),"c02-sharing");
        var image=new java.awt.image.BufferedImage(2,2,java.awt.image.BufferedImage.TYPE_INT_RGB);
        image.setRGB(0,0,0xFFFF00);var png=new java.io.ByteArrayOutputStream();javax.imageio.ImageIO.write(image,"png",png);
        String boundary="c02-"+Db.id();var multipart=new java.io.ByteArrayOutputStream();
        multipart.write(("--"+boundary+"\r\nContent-Disposition: form-data; name=\"file\"; filename=\"C02-test.png\"\r\nContent-Type: image/png\r\n\r\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        multipart.write(png.toByteArray());multipart.write(("\r\n--"+boundary+"--\r\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        var uploaded=http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/attachments"))
            .header("Authorization","Bearer "+tokens.get("employee")).header("Content-Type","multipart/form-data; boundary="+boundary)
            .POST(HttpRequest.BodyPublishers.ofByteArray(multipart.toByteArray())).build(),HttpResponse.BodyHandlers.ofString());
        assertEquals(200,uploaded.statusCode(),uploaded.body());String file=json.readTree(uploaded.body()).path("id").asText();
        String next=OffsetDateTime.now(ZoneOffset.UTC).plusDays(1).withNano(0).toString();
        var body=Map.of("stage","C02测试跟进","note","只包含合成数据","followUpType","WECHAT","nextFollowUpAt",next,"attachmentIds",List.of(file));
        approveFollowup(path,body,"c02-followup");
        var detail=call(200,"GET",path,"employee",null,null);assertEquals(1,detail.path("progress").size());
        assertEquals("WECHAT",detail.at("/progress/0/followUpType").asText());
        assertEquals(OffsetDateTime.parse(next).toInstant(),Instant.parse(detail.at("/progress/0/nextFollowUpAt").asText()));
        assertEquals(file,detail.at("/progress/0/attachments/0/id").asText());
        var downloaded=http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/attachments/"+file))
            .header("Authorization","Bearer "+tokens.get("employee")).GET().build(),HttpResponse.BodyHandlers.ofByteArray());
        assertEquals(200,downloaded.statusCode());assertArrayEquals(png.toByteArray(),downloaded.body());
        assertEquals(404,send("GET","/attachments/"+file,"colleague",null,null).statusCode());
    }

    @Test void c03RejectedWechatStaysOldThenSecondApprovalChangesOnlyRequestedField() throws Exception {
        var body=customerBody();body.put("wechat","qa_old");
        String customer=call(201,"POST","/customers","admin",body,"c03-customer").path("id").asText(),path="/customers/"+customer;
        configureLead(customer,"field:wechat");
        call(200,"PUT",path+"/grants/"+uid("employee"),"admin",Map.of("version",1,"resources",List.of("field:wechat")),null);
        int version=call(200,"GET",path,"employee",null,null).path("expectedVersion").asInt();
        var command=profileRequest(version,Map.of("wechat","qa_new"));
        String first=call(202,"POST",path+"/change-requests","employee",command,"c03-first").path("reviewId").asText();
        assertEquals("qa_old",call(200,"GET",path,"employee",null,null).at("/customer/wechat").asText());
        call(403,"POST","/reviews/"+first+"/decision","employee",Map.of("approve",true,"expectedVersion",version),null);
        call(400,"POST","/reviews/"+first+"/decision","colleague",Map.of("approve",false,"expectedVersion",version,"reason",""),null);
        assertEquals("REJECTED",call(200,"POST","/reviews/"+first+"/decision","colleague",Map.of("approve",false,"expectedVersion",version,"reason","样本需改正"),null).path("status").asText());
        assertEquals("qa_old",call(200,"GET",path,"employee",null,null).at("/customer/wechat").asText());
        String second=call(202,"POST",path+"/change-requests","employee",command,"c03-second").path("reviewId").asText();assertNotEquals(first,second);
        call(200,"POST","/reviews/"+second+"/decision","colleague",Map.of("approve",true,"expectedVersion",version),null);
        var changed=call(200,"GET",path,"employee",null,null);
        assertEquals("qa_new",changed.at("/customer/wechat").asText());assertFalse(changed.path("customer").has("phone"));
        assertEquals("APPROVED",call(200,"GET","/reviews/"+second,"employee",null,null).path("status").asText());
    }

    @Test void progressIsReturnedWithCustomer()throws Exception{
        var customer=create();String id=customer.get("id").asText();
        call(201,"POST","/customers/"+id+"/progress","admin",Map.of("stage","首次接待","note","已确认需求"),"first-contact");
        var detail=call(200,"GET","/customers/"+id,"admin",null,null);
        assertEquals(1,detail.get("progress").size());assertEquals("首次接待",detail.get("progress").get(0).get("stage").asText());
        call(404,"POST","/customers/"+id+"/progress","otherAdmin",Map.of("stage","x"),null);
    }
    @Test void companyProfileIsIdempotentAndContactsCannotMoveBetweenCustomers()throws Exception{
        var body=new LinkedHashMap<String,Object>(Map.of("kind","ENTERPRISE","name","企业客户",
            "ownerId",uid("employee"),"contacts",List.of(Map.of("name","李经理","role","采购"))));
        var start=new CyclicBarrier(2);
        Callable<JsonNode> attempt=()->{
            start.await(5,TimeUnit.SECONDS);
            return call(201,"POST","/customers","admin",body,"profile-create");
        };
        JsonNode created;
        try(var requests=Executors.newVirtualThreadPerTaskExecutor()) {
            var one=requests.submit(attempt);
            var two=requests.submit(attempt);
            created=one.get(25,TimeUnit.SECONDS);
            assertEquals(created,two.get(25,TimeUnit.SECONDS));
        }
        String path="/customers/"+created.path("id").asText();
        var contact=created.path("contacts").get(0);
        assertFalse(contact.path("id").asText().isBlank());
        assertEquals("employee",created.path("ownerName").asText());
        var list=call(200,"GET","/customers","admin",null,null);
        assertEquals(1,list.path("total").asInt());
        assertFalse(list.path("items").get(0).has("contacts"));
        assertEquals("CUSTOMER_POSSIBLE_DUPLICATE",call(409,"POST","/customers","admin",body,"check").path("code").asText());
        var confirmed=new LinkedHashMap<>(body);
        confirmed.put("confirmDuplicate",true);
        assertEquals("IDEMPOTENCY_CONFLICT",call(409,"POST","/customers","admin",confirmed,"profile-create").path("code").asText());
        var another=call(201,"POST","/customers","admin",confirmed,"confirmed");
        assertNotEquals(another.path("id"),created.path("id"));
        var changed=new LinkedHashMap<>(body);
        changed.put("version",1);
        changed.put("contacts",List.of(Map.of("id",contact.path("id").asText(),"name","新联系人")));
        changed.put("ownerId",uid("otherAdmin"));
        call(400,"PUT",path,"admin",changed,null);
        changed.put("ownerId",uid("employee"));
        call(400,"PUT","/customers/"+another.path("id").asText(),"admin",changed,null);
        var updated=call(200,"PUT",path,"admin",changed,null);
        assertEquals(contact.path("id"),updated.path("contacts").get(0).path("id"));
        call(409,"PUT",path,"admin",changed,null);
        call(404,"GET",path,"otherAdmin",null,null);
    }
    @Test void keyedAppendsAndMembershipRejectNewWritesAfterArchive()throws Exception{
        var customer=create();
        String path="/customers/"+customer.path("id").asText();
        var benefit=benefitBody("2020-01-01","2100-12-31",1);
        var stage=Map.of("stage","准备资料");
        var member=Map.of("mallMemberId","member-test","version",0);
        var receipt=call(201,"POST",path+"/benefits","admin",benefit,"grant");
        var entry=call(201,"POST",path+"/progress","admin",stage,"progress");
        assertEquals(entry,call(201,"POST",path+"/progress","admin",stage,"progress"));
        call(409,"POST",path+"/progress","admin",Map.of("stage","已回访"),"progress");
        call(200,"PUT",path+"/membership","admin",member,null);
        call(409,"PUT",path+"/membership","admin",member,null);
        var archived=customerBody();archived.put("status","ARCHIVED");archived.put("version",1);
        call(200,"PUT",path,"admin",archived,null);
        assertEquals(receipt,call(201,"POST",path+"/benefits","admin",benefit,"grant"));
        call(409,"POST",path+"/benefits","admin",benefit,"grant-again");
        call(409,"POST",path+"/progress","admin",stage,"progress-again");
        call(409,"PUT",path+"/membership","admin",Map.of("mallMemberId","other-member","version",1),null);
        var result=call(200,"GET",path,"admin",null,null);
        assertEquals(1,result.path("benefits").size());
        assertEquals(1,result.path("progress").size());
    }

    @Test void participationDetailsFilesAndEmployeeChangesUseCurrentCustomerScope() throws Exception {
        String customer=create().path("id").asText(),path="/customers/"+customer;
        call(200,"PUT",path+"/grants/"+uid("employee"),"admin",Map.of("version",1,"resources",List.of("field:name","field:contacts")),null);
        String file=upload("employee"),foreign=upload("otherAdmin");
        var draft=new HashMap<String,Object>(Map.of("kind","SALON","title","参与原文","businessDate","2026-12-10",
            "ownerId",uid("employee"),"participants",List.of(),"location","合成会场","outcome","实际完成","attachmentIds",List.of(file,foreign)));
        call(404,"POST",path+"/participations","employee",Map.of("participation",draft),"participation-files");
        assertEquals(0,db.count("SELECT count(*) FROM offline_deliveries WHERE customer_id=?",customer));
        draft.put("attachmentIds",List.of(file));
        var receipt=call(201,"POST",path+"/participations","employee",Map.of("participation",draft),"participation-files");
        String delivery=receipt.path("id").asText();
        var record=call(200,"GET","/offline-deliveries/"+delivery,"employee",null,null);
        assertEquals("合成会场",record.path("location").asText());assertEquals("实际完成",record.path("outcome").asText());
        assertEquals(file,record.path("attachments").get(0).path("id").asText());
        assertEquals(1,call(200,"GET","/offline-deliveries?customerId="+customer,"employee",null,null).path("total").asInt());
        assertEquals(200,send("GET","/attachments/"+file,"employee",null,null).statusCode());
        call(200,"PUT",path+"/grants/"+uid("colleague"),"admin",Map.of("version",2,"resources",List.of("field:contacts")),null);
        assertEquals(0,call(200,"GET","/offline-deliveries?customerId="+customer,"colleague",null,null).path("total").asInt());
        assertEquals(404,send("GET","/attachments/"+file,"colleague",null,null).statusCode());
        call(200,"PUT",path+"/service-team","admin",team("colleague","secondFounder",0),"participation-team");
        var request=new HashMap<String,Object>(Map.of("changeType","PARTICIPATION_UPDATE","deliveryId",delivery,"expectedVersion",1,
            "reason","参与内容核对","changes",Map.of("title","批准后的参与内容","location","更新会场")));
        var review=call(202,"POST",path+"/change-requests","employee",request,"participation-change");String reviewId=review.path("reviewId").asText();
        assertEquals("CUSTOMER",call(200,"GET","/offline-deliveries/"+delivery,"employee",null,null).at("/pendingReview/kind").asText());
        assertEquals("参与原文",call(200,"GET","/offline-deliveries/"+delivery,"employee",null,null).path("title").asText());
        call(403,"POST","/reviews/"+reviewId+"/decision","employee",Map.of("approve",true,"expectedVersion",1),null);
        call(200,"POST","/reviews/"+reviewId+"/decision","colleague",Map.of("approve",true,"expectedVersion",1),null);
        var updated=call(200,"GET","/offline-deliveries/"+delivery,"employee",null,null);
        assertEquals("批准后的参与内容",updated.path("title").asText());assertEquals("更新会场",updated.path("location").asText());
        assertEquals(2,updated.path("version").asInt());assertEquals(1,updated.path("attachments").size());
        request.put("expectedVersion",2);request.put("changes",Map.of("outcome","失权后不能生效"));
        String pending=call(202,"POST",path+"/change-requests","employee",request,"participation-revoked").path("reviewId").asText();
        int version=call(200,"GET",path,"admin",null,null).path("expectedVersion").asInt();
        call(200,"PUT",path+"/grants/"+uid("employee"),"admin",Map.of("version",version,"resources",List.of()),null);
        assertEquals(404,send("GET","/attachments/"+file,"employee",null,null).statusCode());
        call(403,"GET","/offline-deliveries?customerId="+customer,"employee",null,null);
        call(403,"POST","/reviews/"+pending+"/decision","colleague",Map.of("approve",true,"expectedVersion",2),null);
        assertEquals("实际完成",db.one("SELECT outcome FROM offline_deliveries WHERE id=?",delivery).get("outcome"));
        db.update("UPDATE attachments SET expires_at=now()-interval '1 minute' WHERE id=?",file);
        new StorageCleanup(db,objectStorage,transactionManager,true).tick();
        assertEquals("READY",db.one("SELECT storage_state FROM attachments WHERE id=?",file).get("storage_state"));
    }
    @Test void attachmentSubmissionIsAtomicAndDownloadsFollowCurrentProgressVisibility() throws Exception {
        String customer=create().path("id").asText(),path="/customers/"+customer;
        call(200,"PUT",path+"/grants/"+uid("employee"),"admin",Map.of("version",1,"resources",List.of("field:name")),null);
        String file=upload("employee"),otherFile=upload("colleague"),foreignFile=upload("otherAdmin");
        call(403,"POST",path+"/progress","employee",Map.of("stage","Contact","attachmentIds",List.of(otherFile)),"bad-owner");
        call(404,"POST",path+"/progress","employee",Map.of("stage","Contact","attachmentIds",List.of(foreignFile)),"bad-company");
        call(404,"POST",path+"/progress","employee",Map.of("stage","Contact","attachmentIds",List.of(file,"missing")),"rollback");
        assertEquals(0,db.count("SELECT count(*) FROM customer_progress WHERE company_id=? AND customer_id=?",company,customer));
        assertEquals(0,db.count("SELECT count(*) FROM customer_progress_attachments WHERE company_id=?",company));
        var body=Map.of("stage","Contact","attachmentIds",List.of(file));
        var progress=approveFollowup(path,body,"with-file");
        assertEquals(file,progress.path("attachments").get(0).path("id").asText());
        assertFalse(progress.path("attachments").get(0).has("object_key"));
        assertEquals(progress.path("reviewRequestId"),call(202,"POST",path+"/progress","employee",body,"with-file").path("reviewId"));
        assertEquals(1,db.count("SELECT count(*) FROM customer_progress_attachments WHERE company_id=?",company));
        call(409,"POST",path+"/progress","employee",body,"reuse");
        assertEquals("Customer followup evidence",send("GET","/attachments/"+file,"employee",null,null).body());
        assertEquals(200,send("GET","/attachments/"+file,"admin",null,null).statusCode());
        assertEquals(200,send("GET","/attachments/"+file,"actualAdmin",null,null).statusCode());
        assertEquals(404,send("GET","/attachments/"+file,"otherAdmin",null,null).statusCode());
        call(200,"PUT",path+"/grants/"+uid("colleague"),"admin",Map.of("version",2,"resources",List.of("field:name")),null);
        assertEquals(404,send("GET","/attachments/"+file,"colleague",null,null).statusCode());
        call(200,"PUT",path+"/grants/"+uid("colleague"),"admin",Map.of("version",3,"resources",List.of("progress:"+progress.path("id").asText())),null);
        assertEquals(200,send("GET","/attachments/"+file,"colleague",null,null).statusCode());
        assertEquals(file,call(200,"GET",path+"/progress","colleague",null,null).get(0).path("attachments").get(0).path("id").asText());
        call(200,"PUT",path+"/grants/"+uid("employee"),"admin",Map.of("version",4,"resources",List.of()),null);
        assertEquals(404,send("GET","/attachments/"+file,"employee",null,null).statusCode());
        call(404,"POST",path+"/progress","employee",body,"with-file");
        call(404,"PUT","/profiles/me","employee",Map.of("version",1,"avatarAttachmentId",file),null);
        call(200,"PUT",path+"/grants/"+uid("colleague"),"admin",Map.of("version",5,"resources",List.of("field:name")),null);
        assertEquals(404,send("GET","/attachments/"+file,"colleague",null,null).statusCode());
        db.update("UPDATE attachments SET expires_at=now()-interval '1 minute' WHERE id=?",file);
        new StorageCleanup(db,objectStorage,transactionManager,true).tick();
        assertEquals("READY",db.one("SELECT storage_state FROM attachments WHERE id=?",file).get("storage_state"));
        db.update("UPDATE attachments SET expires_at=NULL WHERE id=?",file);
        assertEquals(200,send("GET","/attachments/"+file,"admin",null,null).statusCode());
    }

    @Test void creatingEntryWithSameKeyDoesNotDuplicateAfterRetry() throws Exception {
        String id=create().path("id").asText(),path="/customers/"+id+"/entries";
        var body=Map.of("title","喜好","content","安静座位","version",0);
        var first=call(201,"POST",path,"admin",body,"entry-create");
        assertEquals(first,call(201,"POST",path,"admin",body,"entry-create"));
        call(409,"POST",path,"admin",Map.of("title","喜好","content","不同资料","version",0),"entry-create");
        assertEquals(1,db.count("SELECT count(*) FROM customer_entries WHERE company_id=? AND customer_id=?",company,id));
        assertEquals(2,call(200,"GET","/customers/"+id,"admin",null,null).path("customer").path("version").asInt());
    }

    @Test void entryVersionAndConcurrentGrantCommandsDoNotOverwriteEachOther() throws Exception {
        String id=create().path("id").asText(),path="/customers/"+id;
        var entry=call(201,"POST",path+"/entries","admin",Map.of("title","关系","content","家庭信息","version",0),null);
        var change=Map.of("title","关系","content","修订内容","version",1);
        call(200,"PUT",path+"/entries/"+entry.path("id").asText(),"admin",change,null);
        call(409,"PUT",path+"/entries/"+entry.path("id").asText(),"admin",change,null);
        var gate=new CyclicBarrier(2);
        Callable<Integer> first=()->{gate.await();return send("PUT",path+"/grants/"+uid("employee"),"admin",Map.of("version",3,"resources",List.of("field:name")),null).statusCode();};
        Callable<Integer> second=()->{gate.await();return send("PUT",path+"/grants/"+uid("colleague"),"secondFounder",Map.of("version",3,"resources",List.of("field:phone")),null).statusCode();};
        try(var pool=Executors.newVirtualThreadPerTaskExecutor()) {
            var f=pool.submit(first);var s=pool.submit(second);
            assertEquals(Set.of(200,409),Set.of(f.get(20,TimeUnit.SECONDS),s.get(20,TimeUnit.SECONDS)));
        }
        assertEquals(1,call(200,"GET",path+"/grants","admin",null,null).size());
        assertEquals(4,call(200,"GET",path,"admin",null,null).path("customer").path("version").asInt());
    }

    @Test void sharesOnlySelectedResourcesAndRevokesAccessIncludingRetries() throws Exception {
        String id=create().path("id").asText(),path="/customers/"+id;
        call(404,"GET",path,"employee",null,null);
        call(200,"GET",path,"actualAdmin",null,null);
        call(403,"PUT",path,"employee",Map.of(),null);
        var entry=call(201,"POST",path+"/entries","admin",Map.of("title","喜好","content","喜欢茶","version",0),null);
        String resource="entry:"+entry.path("id").asText();
        var share=Map.of("version",2,"resources",List.of("field:name",resource));
        call(200,"PUT",path+"/grants/"+uid("employee"),"admin",share,null);
        call(409,"PUT",path+"/grants/"+uid("employee"),"admin",share,null);
        var detail=call(200,"GET",path,"employee",null,null);
        assertEquals(Set.of("id","name"),json.convertValue(detail.path("customer"),Map.class).keySet());
        assertFalse(detail.has("membership"));assertFalse(detail.has("benefits"));
        assertEquals(1,detail.path("entries").size());
        assertEquals(0,call(200,"GET","/customers?search=13800000000","employee",null,null).path("total").asInt());
        assertEquals(1,call(200,"GET","/customers","employee",null,null).path("total").asInt());
        call(403,"GET","/customers/external/mall-1","employee",null,null);
        call(403,"GET",path+"/benefits","employee",null,null);
        call(403,"GET",path+"/grants","employee",null,null);
        call(201,"POST",path+"/entries","secondFounder",Map.of("title","住址","content","未分享地址","version",0),null);
        assertEquals(1,call(200,"GET",path,"employee",null,null).path("entries").size());
        assertEquals(2,call(200,"GET",path,"secondFounder",null,null).path("entries").size());
        approveFollowup(path,Map.of("stage","接待","note","已接待"),"follow");
        call(409,"POST",path+"/progress","employee",Map.of("stage","不同"),"follow");
        call(400,"POST",path+"/progress","employee",Map.of("stage","接待"),null);
        call(200,"PUT",path+"/grants/"+uid("colleague"),"admin",Map.of("version",4,"resources",List.of("field:name")),null);
        assertEquals(0,call(200,"GET",path+"/progress","colleague",null,null).size());
        call(400,"PUT",path+"/grants/"+uid("pending"),"admin",Map.of("version",5,"resources",List.of("field:name")),null);
        call(400,"PUT",path+"/grants/"+uid("employee"),"admin",Map.of("version",5,"resources",List.of("entry:missing")),null);
        call(400,"PUT",path+"/grants/"+uid("otherAdmin"),"admin",Map.of("version",5,"resources",List.of("field:name")),null);
        call(200,"PUT",path+"/grants/"+uid("employee"),"admin",Map.of("version",5,"resources",List.of()),null);
        call(404,"GET",path,"employee",null,null);
        call(404,"POST",path+"/progress","employee",Map.of("stage","接待","note","已接待"),"follow");
        assertEquals(0,call(200,"GET","/customers","employee",null,null).path("total").asInt());
        assertEquals(1,db.count("SELECT count(*) FROM customer_progress WHERE company_id=? AND customer_id=?",company,id));
    }

    private JsonNode approveFollowup(String path,Object body,String key)throws Exception{
        db.update("INSERT INTO reporting_relations(company_id,employee_id,manager_id) VALUES (?,?,?)",company,uid("employee"),uid("colleague"));
        var receipt=call(202,"POST",path+"/progress","employee",body,key);
        assertEquals(receipt,call(202,"POST",path+"/progress","employee",body,key));
        assertEquals("PENDING_REVIEW",receipt.path("status").asText());
        assertEquals(uid("colleague"),receipt.path("reviewerId").asText());
        var review="/reviews/"+receipt.path("reviewId").asText();
        assertEquals(0,call(200,"GET",path+"/progress","admin",null,null).size());
        var pending=call(200,"GET",review,"colleague",null,null);
        assertEquals("DIRECT_MANAGER",pending.path("approval_mode").asText());
        for(var file:pending.at("/candidate/attachments"))
            assertEquals(200,send("GET","/attachments/"+file.path("id").asText(),"colleague",null,null).statusCode());
        var decision=Map.of("approve",true,"expectedVersion",0);
        call(403,"POST",review+"/decision","employee",decision,null);
        call(409,"POST",review+"/decision","colleague",Map.of("approve",true,"expectedVersion",1),null);
        call(200,"POST",review+"/decision","colleague",decision,null);
        call(409,"POST",review+"/decision","colleague",decision,null);
        var progress=call(200,"GET",path+"/progress","employee",null,null).get(0);
        assertEquals(uid("employee"),progress.path("actorId").asText());
        assertEquals("colleague",progress.path("approvedByName").asText());
        assertEquals(receipt.path("reviewId"),progress.path("reviewRequestId"));
        return progress;
    }

    @Test void ownerProjectionAndFollowupReservationLifecycle()throws Exception{
        var owners=List.of(uid("employee"),uid("colleague"));
        var draft=new LinkedHashMap<String,Object>(Map.of("kind","INDIVIDUAL","name","Owned","phone","13812345678","tier","GOLD"));
        call(400,"POST","/customers","admin",draft,null);
        call(400,"GET","/customers?tier=GOLD","admin",null,null);
        draft.remove("tier");draft.put("ownerIds",List.of(uid("pending")));
        call(400,"POST","/customers","admin",draft,null);
        draft.put("ownerIds",List.of(owners.getFirst(),owners.getLast(),owners.getFirst()));
        var created=call(201,"POST","/customers","admin",draft,null);
        assertEquals(json.valueToTree(owners),created.path("ownerIds"));
        assertEquals("employee、colleague",created.path("ownerName").asText());
        String path="/customers/"+created.path("id").asText();
        assertEquals(1,call(200,"GET","/customers?ownerId="+owners.getLast()+"&search=colleague","admin",null,null).path("total").asInt());
        var detail=call(200,"GET",path,"employee",null,null);
        assertFalse(detail.path("customer").has("phone"));
        assertTrue(detail.path("canAppendProgress").asBoolean());
        assertFalse(detail.path("canReadParticipations").asBoolean());
        assertFalse(detail.path("canRegisterParticipation").asBoolean());
        assertEquals(0,call(200,"GET","/customers?search=13812345678","employee",null,null).path("total").asInt());
        db.update("INSERT INTO reporting_relations(company_id,employee_id,manager_id) VALUES (?,?,?)",company,uid("employee"),uid("admin"));
        String file=upload("employee");
        var body=Map.of("stage","拜访","attachmentIds",List.of(file,upload("employee")));
        var review="/reviews/"+call(202,"POST",path+"/progress","employee",body,"pending").path("reviewId").asText();
        assertEquals(404,send("GET","/attachments/"+file,"colleague",null,null).statusCode());
        assertEquals(0,call(200,"GET",path,"colleague",null,null).path("pendingProgress").size());
        assertTrue(call(200,"GET",path,"admin",null,null).at("/customer/lastFollowUpAt").isNull());
        call(409,"POST",path+"/progress","employee",body,"occupied");
        call(400,"POST",review+"/decision","admin",Map.of("approve",false,"expectedVersion",0),null);
        call(200,"POST",review+"/decision","admin",Map.of("approve",false,"expectedVersion",0,"reason","补充"),null);
        assertEquals("补充",call(200,"GET",path,"employee",null,null).at("/pendingProgress/0/rejectReason").asText());
        var withdraw="/reviews/"+call(202,"POST",path+"/progress","employee",body,"retry").path("reviewId").asText()+"/withdraw-customer";
        call(403,"POST",withdraw,"colleague",null,"withdraw");
        call(200,"POST",withdraw,"employee",null,"withdraw");
        call(200,"POST",withdraw,"employee",null,"withdraw");
        var stale="/reviews/"+call(202,"POST",path+"/progress","employee",body,"stale").path("reviewId").asText();
        draft.put("version",1);draft.put("ownerIds",List.of());
        call(200,"PUT",path,"admin",draft,null);
        call(409,"PUT",path,"secondFounder",draft,null);
        call(404,"GET",path,"employee",null,null);
        call(404,"POST",path+"/progress","employee",body,"removed");
        call(403,"POST",stale+"/decision","admin",Map.of("approve",true,"expectedVersion",0),null);
        draft.put("version",2);draft.put("status","ARCHIVED");
        call(200,"PUT",path,"admin",draft,null);
        call(409,"POST",stale+"/decision","admin",Map.of("approve",true,"expectedVersion",0),null);
        call(200,"POST",stale+"/withdraw-customer","employee",null,"release");
        assertEquals(0,call(200,"GET",path+"/progress","admin",null,null).size());
    }
}
