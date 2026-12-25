package cn.workpanel.module.organization;
import cn.workpanel.core.*;
import cn.workpanel.module.memory.application.*;
import cn.workpanel.module.memory.infrastructure.*;
import cn.workpanel.support.IntegrationTestSupport;
import cn.workpanel.*;import cn.workpanel.module.organization.application.ContractReminders;import org.springframework.beans.factory.annotation.Autowired;import org.springframework.boot.test.context.SpringBootTest;import org.junit.jupiter.api.Test;import java.time.*;import java.util.*;import static org.junit.jupiter.api.Assertions.*;
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.admin-account=integration-admin","app.admin-password=Initial-test-password-2026","app.web-admin-account=hr-designated","app.admin-phone=13900000001","app.jobs-enabled=false"})
class HrContractIntegrationTest extends IntegrationTestSupport {
 @org.springframework.test.context.DynamicPropertySource
 static void isolateQueues(org.springframework.test.context.DynamicPropertyRegistry properties) {
  cn.workpanel.support.QueueTestSchema.register(properties);
 }
 void oldGrant(String who,String level){db.update("INSERT INTO hr_grants(company_id,user_id,access) VALUES (?,?,?)",company,who,level);}
 @Autowired ContractReminders reminders;
 @org.junit.jupiter.api.BeforeEach void designated(org.junit.jupiter.api.TestInfo info){
  if(info.getTestMethod().orElseThrow().getName().startsWith("configuredFallback"))return;
  db.update("UPDATE users SET account='hr-designated' WHERE id=?",admin);
  db.update("UPDATE sessions SET web_admin=true WHERE user_id=?",admin);
 }
 @Test void onlyDesignatedAdminCanAccessArchivesAndReceiveReminders() throws Exception {
  String id=call(200,"POST","/hr/contracts",admin,command(attachment(admin))).get("id").asText();
  call(403,"GET","/hr/me",reviewer,null);
  call(403,"GET","/hr/contracts/"+id,reviewer,null);
  assertEquals(1,reminders.scan(LocalDate.now(ZoneId.of("Asia/Shanghai")),company));
  messages.deliverNow();
  assertEquals(1,call(200,"GET","/hr/reminders",admin,null).size());
  call(403,"GET","/hr/reminders",reviewer,null);
 }
 @Test void configuredFallbackRestoresSameNonCrmRequestWithoutChangingItsCandidate()throws Exception {
  db.update("DELETE FROM reporting_relations WHERE company_id=? AND employee_id=?",company,admin);
  String request=call(200,"POST","/organization/users/"+employee+"/revisions",admin,
    Map.of("version",1,"reason","后备审核验收","name","等待后备审批")).path("id").asText();
  assertEquals(0,call(200,"GET","/reviews/"+request,admin,null).path("steps").size());
  String path="/reviews/fallback-reviewer";
  call(403,"GET",path,employee,null);
  call(400,"PUT",path,admin,Map.of("reviewerId",employee,"version",0,"reason","不能选择无管理资格员工"));
  call(400,"PUT",path,admin,Map.of("reviewerId",foreign,"version",0,"reason","不能跨公司"));
  call(200,"PUT",path,admin,Map.of("reviewerId",admin,"version",0,"reason","公司配置不能让本人自审"));
  assertEquals(0,call(200,"GET","/reviews/"+request,admin,null).path("steps").size());
  call(200,"PUT",path,admin,Map.of("reviewerId",reviewer,"version",1,"reason","配置明确的后备负责人"));
  call(409,"PUT",path,admin,Map.of("reviewerId",reviewer,"version",1,"reason","旧版本不能覆盖"));
  var current=call(200,"GET","/reviews/"+request,admin,null);
  assertEquals(reviewer,current.path("steps").get(0).path("reviewer_id").asText());
  assertNotEquals("等待后备审批",db.one("SELECT name FROM users WHERE id=?",employee).get("name"));
  call(200,"POST","/reviews/"+request+"/decision",reviewer,Map.of("approve",true,"expectedVersion",current.get("expected_version").asInt()));
  assertEquals("等待后备审批",db.one("SELECT name FROM users WHERE id=?",employee).get("name"));
 }
 @Autowired cn.workpanel.module.message.application.MessageApplicationService messages;
 @org.junit.jupiter.api.AfterEach void closeEvents(){db.update("UPDATE users SET account=? WHERE id=?","org-"+admin,admin);db.update("UPDATE outbox_events SET delivered_at=now() WHERE company_id=?",company);}

 String attachment(String owner){return attachment(owner,employee);}
 String attachment(String owner,String person){
  String id=Db.id();byte[] data=id.getBytes(java.nio.charset.StandardCharsets.UTF_8);
  db.update("INSERT INTO attachments(id,company_id,owner_id,filename,content_type,data,file_hash,contract_intake,signed_for) VALUES (?,?,?,'contract.pdf','application/pdf',?,?,true,?)",id,company,owner,data,Db.hash(data),person);return id;
 }
 Map<String,Object> command(String file){return new LinkedHashMap<>(Map.of("employeeId",employee,"title","劳动合同","startsOn",LocalDate.now().minusDays(1).toString(),"endsOn",LocalDate.now(ZoneId.of("Asia/Shanghai")).plusDays(30).toString(),"signedOn",LocalDate.now(ZoneId.of("Asia/Shanghai")).toString(),"signedConfirmed",true,"attachmentId",file,"recipients",List.of(admin),"version",0));}
 @Test void employeeFilterAppliesBeforeContractCountAndPagination() throws Exception {
  var first=command(attachment(admin));call(200,"POST","/hr/contracts",admin,first);
  var second=command(attachment(admin,colleague));second.put("employeeId",colleague);call(200,"POST","/hr/contracts",admin,second);
  var result=call(200,"GET","/hr/contracts?employeeId="+employee+"&limit=1",admin,null);
  assertEquals(1,result.path("total").asInt());assertEquals(employee,result.at("/items/0/employee_id").asText());
  assertEquals(0,call(200,"GET","/hr/contracts?employeeId="+employee+"&cursor=1",admin,null).path("items").size());
  assertEquals(0,call(200,"GET","/hr/contracts?employeeId="+foreign,admin,null).path("total").asInt());
  call(403,"GET","/hr/contracts?employeeId="+employee,founder,null);
 }
 @Test void archivePermissionsAndVersion() throws Exception {
  String file=attachment(admin);var b=command(file);b.remove("recipients");var c=call(200,"POST","/hr/contracts",admin,b);
  assertEquals(admin,c.get("recipients").get(0).asText());
  String id=c.get("id").asText();oldGrant(employee,"READ");oldGrant(colleague,"MANAGE");
  for(String who:List.of(employee,colleague,founder,leader,foreign)){
   call(403,"GET","/hr/contracts/"+id,who,null);call(403,"POST","/hr/contracts",who,b);
  }
  b.put("version",1);call(400,"PUT","/hr/contracts/"+id,admin,b);b.put("attachmentId",attachment(admin));call(200,"PUT","/hr/contracts/"+id,admin,b);call(409,"PUT","/hr/contracts/"+id,admin,b);
  call(404,"PUT","/hr/grants/"+employee,admin,Map.of("access","MANAGE","version",1));call(404,"GET","/attachments/"+file,employee,null);
 }
 @Test void initialDraftChangesArePrivateVersionedAndNeverSignOrRemind() throws Exception {
  var path="/hr/employees/"+employee+"/contract-draft";
  var initial=call(200,"GET",path,admin,null);
  assertEquals("DRAFT",initial.path("status").asText());
  assertEquals("组织测试",initial.at("/fields/employer").asText());
  assertFalse(initial.path("fields").has("pay"));
  oldGrant(employee,"MANAGE");
  for(var denied:List.of(employee,founder,leader,foreign))call(403,"GET",path,denied,null);
  call(404,"GET","/hr/employees/"+foreign+"/contract-draft",admin,null);
  var body=Map.of("version",1,"fields",Map.of("work","运营"));
  call(403,"PUT",path,employee,body);
  call(400,"PUT",path,admin,Map.of("version",1,"fields",Map.of("status","SIGNED")));
  var saved=call(200,"PUT",path,admin,body);
  assertEquals(2,saved.path("version").asInt());assertEquals("运营",saved.at("/fields/work").asText());
  call(409,"PUT",path,admin,body);
  call(200,"PUT",path,admin,Map.of("version",2,"fields",Map.of("work","运营")));
  db.update("UPDATE users SET status='DISABLED' WHERE id=?",employee);
  db.update("UPDATE users SET status='ACTIVE' WHERE id=?",employee);
  assertEquals(saved,call(200,"GET",path,admin,null));
  assertEquals(2,db.count("SELECT count(*) FROM employee_contract_draft_versions WHERE employee_id=?",employee));
  assertEquals(0,call(200,"GET","/hr/contracts",admin,null).path("total").asInt());
  assertEquals(0,reminders.scan(LocalDate.now(),company));
 }
 @Test void remindersAreScopedAndDeduplicated() throws Exception {var b=command(attachment(admin));String id=call(200,"POST","/hr/contracts",admin,b).get("id").asText();LocalDate today=LocalDate.now(ZoneId.of("Asia/Shanghai"));assertEquals(1,reminders.scan(today,company));assertEquals(0,reminders.scan(today,company));assertEquals(1,db.count("SELECT count(*) FROM outbox_events WHERE object_id=? AND type='CONTRACT_EXPIRY'",id));assertEquals(0,reminders.scan(today,"missing"));}
 @Test void invalidDataRollsBack() throws Exception {var b=command(attachment(admin));b.put("endsOn","2020-01-01");call(400,"POST","/hr/contracts",admin,b);b.put("endsOn",LocalDate.now().plusDays(30).toString());b.put("recipients",List.of(employee));call(400,"POST","/hr/contracts",admin,b);assertEquals(0,db.count("SELECT count(*) FROM employee_contracts WHERE company_id=?",company));call(404,"PUT","/hr/grants/"+employee,founder,Map.of("access","MANAGE","version",0));}

 @Test void uploaderLosesAccessAndCannotReuseContract() throws Exception {
  String file=attachment(admin);String id=call(200,"POST","/hr/contracts",admin,command(file)).get("id").asText();
  db.update("UPDATE attachments SET owner_id=? WHERE id=?",employee,file);oldGrant(employee,"MANAGE");
  call(404,"PUT","/profiles/me",employee,Map.of("version",1,"avatarAttachmentId",file));
  call(404,"GET","/attachments/"+file,employee,null);assertEquals(1,reminders.scan(LocalDate.now(ZoneId.of("Asia/Shanghai")),company));assertEquals(0,db.count("SELECT count(*) FROM outbox_events WHERE object_id=? AND recipient_id=?",id,employee));
 }
 @Test void grantAndDutiesRejectStaleVersion() throws Exception {
  call(200,"PUT","/hr/employees/"+employee+"/duties",admin,Map.of("duties","负责客户服务","version",0));call(409,"PUT","/hr/employees/"+employee+"/duties",admin,Map.of("duties","旧版本覆盖","version",0));
  oldGrant(employee,"READ");call(404,"PUT","/hr/grants/"+employee,admin,Map.of("access","MANAGE","version",0));
  call(403,"PUT","/hr/employees/"+employee+"/duties",employee,Map.of("duties","越权","version",1));
  call(403,"GET","/hr/employees",employee,null);var people=call(200,"GET","/hr/employees",admin,null);assertFalse(people.toString().contains("password_hash"));assertFalse(people.toString().contains("id_card_number"));
 }

 @Test void dutyWriteWaitingOnRevocationRechecksAuthorization() throws Exception {
  var transaction = new org.springframework.transaction.support.TransactionTemplate(manager);
  try (var pool = java.util.concurrent.Executors.newSingleThreadExecutor()) {
   var write = transaction.execute(status -> {
    db.one("SELECT id FROM users WHERE id=? FOR UPDATE",admin);
    db.update("UPDATE users SET role='EMPLOYEE' WHERE id=?",admin);
    var pending = pool.submit(() -> rawStatus("PUT","/hr/employees/"+employee+"/duties",admin,Map.of("duties","不应保存","version",0)));
    long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(8);
    while (!pending.isDone() && System.nanoTime() < deadline) {
     db.rows("SELECT pg_stat_clear_snapshot()");
     if (db.count("SELECT count(*) FROM pg_stat_activity WHERE wait_event_type='Lock' AND query LIKE ?",
         "SELECT id FROM users WHERE company_id=% FOR SHARE") > 0) return pending;
     java.util.concurrent.locks.LockSupport.parkNanos(java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(20));
    }
    fail("Expected duty request to wait for the employee lock");
    return pending;
   });
   assertEquals(403,write.get(10,java.util.concurrent.TimeUnit.SECONDS));
  }
  assertEquals(0,db.count("SELECT count(*) FROM employee_duties WHERE company_id=?",company));
 }

 @Test void concurrentReminderScansWriteOnce() throws Exception {
  String id=call(200,"POST","/hr/contracts",admin,command(attachment(admin))).get("id").asText();
  try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)){
   var jobs=pool.invokeAll(List.of(()->reminders.scan(LocalDate.now(ZoneId.of("Asia/Shanghai")),company),()->reminders.scan(LocalDate.now(ZoneId.of("Asia/Shanghai")),company)));
   for(var job:jobs)job.get();
  }
  assertEquals(1,db.count("SELECT count(*) FROM outbox_events WHERE object_id=? AND type='CONTRACT_EXPIRY'",id));
 }
 @Test void pendingAndDisabledRecipientCannotReceive() throws Exception {
  call(200,"POST","/hr/contracts",admin,command(attachment(admin)));
  db.update("UPDATE users SET must_change_password=true WHERE id IN (?,?)",admin,reviewer);assertEquals(0,reminders.scan(LocalDate.now(ZoneId.of("Asia/Shanghai")),company));
  db.update("UPDATE users SET status='DISABLED' WHERE id=?",admin);assertEquals(0,reminders.scan(LocalDate.now(ZoneId.of("Asia/Shanghai")),company));call(401,"GET","/hr/me",admin,null);
 }

 @Test void historyAndCrossCompanyScope() throws Exception {
  var b=command(attachment(admin));String id=call(200,"POST","/hr/contracts",admin,b).get("id").asText();b.put("version",1);b.put("title","续期日期更正");b.put("attachmentId",attachment(admin));call(200,"PUT","/hr/contracts/"+id,admin,b);
  var history=call(200,"GET","/hr/contracts/"+id+"/history",admin,null);assertEquals(2,history.size());assertEquals("劳动合同",history.get(1).get("snapshot").get("title").asText());
  var f=db.one("SELECT company_id,department_id FROM users WHERE id=?",foreign);String otherAdmin=user(Db.str(f,"company_id"),Db.str(f,"department_id"),"","ADMIN",true);
  call(403,"GET","/hr/contracts/"+id,otherAdmin,null);call(403,"GET","/hr/contracts/"+id+"/history",otherAdmin,null);call(404,"GET","/attachments/"+b.get("attachmentId"),otherAdmin,null);
  assertEquals(3,call(200,"GET","/hr/employees?cursor=0&limit=3",admin,null).size());call(400,"GET","/hr/employees?cursor=-1",admin,null);
 }
 @Test void deliveryAndRevocationAreAtomic() throws Exception {
  String id=call(200,"POST","/hr/contracts",admin,command(attachment(admin))).get("id").asText();reminders.scan(LocalDate.now(ZoneId.of("Asia/Shanghai")),company);
  try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)) {
   var delivery=pool.submit(()->{messages.deliverNow();return true;});
   var revoke=pool.submit(()->db.update("UPDATE users SET role='EMPLOYEE' WHERE id=?",admin));
   delivery.get(30,java.util.concurrent.TimeUnit.SECONDS);revoke.get(30,java.util.concurrent.TimeUnit.SECONDS);
  }
  call(403,"GET","/notifications?type=CONTRACT_EXPIRY",admin,null);call(403,"GET","/hr/reminders",admin,null);
 }
 @Test void removedRecipientDoesNotReceiveQueuedNotification() throws Exception {
  var b=command(attachment(admin));String id=call(200,"POST","/hr/contracts",admin,b).get("id").asText();
  db.update("UPDATE contract_recipients SET user_id=? WHERE contract_id=?",leader,id);
  String stale=Db.id();db.update("INSERT INTO outbox_events(id,company_id,recipient_id,type,object_id,body,dedup_key) VALUES (?,?,?,'CONTRACT_EXPIRY',?,'{}',?)",stale,company,leader,id,stale);
  reminders.scan(LocalDate.now(ZoneId.of("Asia/Shanghai")),company);messages.deliverNow();
  assertEquals(0,db.count("SELECT count(*) FROM notifications WHERE id=?",stale));assertEquals(1,call(200,"GET","/hr/reminders",admin,null).size());
  String task=Db.id();db.update("INSERT INTO outbox_events(id,company_id,recipient_id,type,object_id,body,dedup_key,delivered_at) VALUES (?,?,?,'TASK_EVENT',?,'{}',?,now())",task,company,leader,task,task);
  db.update("INSERT INTO notifications(id,company_id,recipient_id,type,object_id,body) VALUES (?,?,?,'CONTRACT_EXPIRY',?,'{}'),(?,?,?,'TASK_EVENT',?,'{}')",stale,company,leader,id,task,company,leader,task);
  var list=call(200,"GET","/notifications",leader,null);assertEquals(1,list.get("total").asInt());assertEquals(1,list.get("unread").asInt());
  call(409,"POST","/notifications/"+stale+"/read",leader,null);call(200,"POST","/notifications/read-all",leader,null);
  assertEquals(1,db.count("SELECT count(*) FROM notifications WHERE id=? AND NOT is_read",stale));
 }
 @Test void archiveAndAvatarCannotShareAttachmentConcurrently() throws Exception {
  String file=attachment(admin);var b=command(file);
  try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)) {
   var archive=pool.submit(()->rawStatus("POST","/hr/contracts",admin,b));
   var avatar=pool.submit(()->rawStatus("PUT","/profiles/me",admin,Map.of("version",1,"avatarAttachmentId",file)));
   int ar=archive.get(30,java.util.concurrent.TimeUnit.SECONDS), av=avatar.get(30,java.util.concurrent.TimeUnit.SECONDS);
   assertTrue(ar==200&&av==404,"archive="+ar+", avatar="+av);
  }
  assertFalse(db.count("SELECT count(*) FROM employee_contracts c JOIN users u ON u.profile->>'avatarAttachmentId'=c.attachment_id WHERE c.attachment_id=?",file)>0);
 }
 int rawStatus(String method,String path,String who,Object body) throws Exception {
  return http.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://127.0.0.1:"+port+"/api"+path)).header("Authorization","Bearer "+tokens.get(who)).header("Content-Type","application/json").method(method,java.net.http.HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body))).build(),java.net.http.HttpResponse.BodyHandlers.ofString()).statusCode();
 }

 @Test void remindersListAllOverdueAndUpcomingContractsBeforeNotificationsAreSent() throws Exception {
  LocalDate today = LocalDate.now(ZoneId.of("Asia/Shanghai"));
  Map<String, Integer> dates = new LinkedHashMap<>();
  for (int days : new int[]{-180, -1, 0, 1, 7, 30, 31, 60, 61}) {
   var body = command(attachment(admin));
   body.put("startsOn", today.minusDays(365).toString());
   body.put("endsOn", today.plusDays(days).toString());
   body.put("signedOn", today.minusDays(365).toString());
   String id = call(200, "POST", "/hr/contracts", admin, body).path("id").asText();
   dates.put(id, days);
  }

  assertEquals(0, db.count("SELECT count(*) FROM notifications WHERE company_id=? AND type='CONTRACT_EXPIRY'", company));
  var list = call(200, "GET", "/hr/reminders", admin, null);
  assertEquals(8, list.size());
  var expectedIds = dates.entrySet().stream().filter(e -> e.getValue() <= 60).map(Map.Entry::getKey).toList();
  var actualIds = new ArrayList<String>();
  for (var row : list) {
   String id = row.path("object_id").asText();
   int days = dates.get(id);
   actualIds.add(id);
   assertEquals(id, row.path("id").asText());
   assertEquals(1, row.path("version").asInt());
   assertEquals(today.plusDays(days).toString(), row.path("ends_on").asText());
   assertEquals(Math.max(0, days), row.path("remainingDays").asInt());
   assertEquals(days <= 30 ? 30 : 60, row.path("days").asInt());
   assertEquals(days < 0 ? "EXPIRED" : days <= 30 ? "URGENT" : "SOON", row.path("level").asText());
  }
  assertEquals(expectedIds, actualIds);
  call(403, "GET", "/hr/reminders", reviewer, null);

  assertEquals(2, reminders.scan(today, company));
  for (var entry : dates.entrySet()) {
   assertEquals(Set.of(60, 30).contains(entry.getValue()) ? 1 : 0,
     db.count("SELECT count(*) FROM outbox_events WHERE object_id=?", entry.getKey()));
  }
  assertEquals(2, reminders.scan(today.minusDays(30), company));
  messages.deliverNow();
  assertEquals(list, call(200, "GET", "/hr/reminders", admin, null));

  var expiring=call(200,"GET","/hr/contracts?filter=EXPIRING&limit=100",admin,null);
  assertEquals(6,expiring.path("total").asInt());
  for(var row:expiring.path("items")){
   long days=java.time.temporal.ChronoUnit.DAYS.between(today,LocalDate.parse(row.path("ends_on").asText()));
   assertEquals((int)days,row.path("remainingDays").asInt());
   assertEquals(days<=30?"URGENT":"SOON",row.path("expiryLevel").asText());
  }
  var b=command(attachment(admin));b.put("startsOn","0000-01-01");call(400,"POST","/hr/contracts",admin,b);
 }

 @Test void manualReminderRunDeliversBothNodesImmediatelyWithoutDuplicates() throws Exception {
  LocalDate today=LocalDate.now(ZoneId.of("Asia/Shanghai"));
  var sixty=command(attachment(admin));sixty.put("endsOn",today.plusDays(60).toString());call(200,"POST","/hr/contracts",admin,sixty);
  var thirty=command(attachment(admin));thirty.put("endsOn",today.plusDays(30).toString());call(200,"POST","/hr/contracts",admin,thirty);
  var first=call(200,"POST","/hr/reminders/run",admin,null);
  assertEquals(2,first.path("queued").asInt());
  var reminders=call(200,"GET","/hr/reminders",admin,null);
  assertEquals(2,reminders.size());
  assertEquals(Set.of(60,30),Set.of(reminders.get(0).path("days").asInt(),reminders.get(1).path("days").asInt()));
  assertEquals(2,db.count("SELECT count(*) FROM notifications WHERE company_id=? AND recipient_id=? AND type='CONTRACT_EXPIRY'",company,admin));
  var second=call(200,"POST","/hr/reminders/run",admin,null);
  assertEquals(0,second.path("queued").asInt());
  assertEquals(2,call(200,"GET","/hr/reminders",admin,null).size());
  assertEquals(2,db.count("SELECT count(*) FROM notifications WHERE company_id=? AND recipient_id=? AND type='CONTRACT_EXPIRY'",company,admin));
 }

 @Test void terminationDisablesEmployeeAndRevokesSessionsInTheSameTransaction() throws Exception {
  String password = "Contract-test-password-2026";
  db.update("UPDATE users SET password_hash=? WHERE id=?",
    new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder(4).encode(password), employee);
  db.update("INSERT INTO reporting_relations VALUES (?,?,?)", employee, leader, company);
  var contract = command(attachment(admin));
  contract.put("monthlySalary", "8000");
  var created = call(200, "POST", "/hr/contracts", admin, contract);
  String id = created.path("id").asText();
  String path = "/hr/contracts/" + id;
  LocalDate today = LocalDate.now(ZoneId.of("Asia/Shanghai"));
  assertEquals(1, reminders.scan(today, company));
  messages.deliverNow();
  assertEquals(1, call(200, "GET", "/hr/reminders", admin, null).size());
  call(409, "POST", path + "/terminate", admin, Map.of("version", 0, "reason", "旧版本", "effectiveOn", today.toString()));
  call(400, "POST", path + "/terminate", admin, Map.of("version", 1, "reason", "未来日期", "effectiveOn", today.plusDays(1).toString()));
  call(200, "GET", "/auth/me", employee, null);
  var ended = call(200, "POST", path + "/terminate", admin,
    Map.of("version", 1, "reason", "协商终止", "effectiveOn", today.toString()));
  assertEquals("TERMINATED", ended.path("status").asText());
  assertEquals(2, ended.path("version").asInt());
  assertEquals("DISABLED", call(200, "GET", "/admin/console/employees?search=" + employee, admin, null)
    .at("/items/0/status").asText());
  assertEquals("8000.00", call(200, "GET", "/admin/console/employees/" + employee + "/archive", admin, null).path("salary").asText());
  assertEquals(leader, db.one("SELECT manager_id FROM reporting_relations WHERE employee_id=?", employee).get("manager_id"));
  assertEquals(0, db.count("SELECT count(*) FROM sessions WHERE user_id=?", employee));
  call(401, "GET", "/auth/me", employee, null);
  assertEquals("ACCOUNT_DISABLED", call(403, "POST", "/auth/login", employee,
    Map.of("account", "org-" + employee, "password", password)).path("code").asText());
  assertEquals(0, call(200, "GET", "/hr/reminders", admin, null).size());
  assertEquals(2, call(200, "GET", path + "/history", admin, null).size());
  var renewal = command(attachment(admin));
  renewal.put("version", 2);
  renewal.put("endsOn", today.plusDays(90).toString());
  call(409, "POST", path + "/renew", admin, renewal);
 }

 @Test void terminationProtectsTheLastAdministrator() throws Exception {
  db.update("UPDATE users SET status='DISABLED' WHERE id=?", reviewer);
  var command = command(attachment(admin, admin));
  command.put("employeeId", admin);
  String id = call(200, "POST", "/hr/contracts", admin, command).path("id").asText();
  String path = "/hr/contracts/" + id;
  var blocked = call(400, "POST", path + "/terminate", admin,
    Map.of("version", 1, "reason", "协商终止", "effectiveOn", LocalDate.now(ZoneId.of("Asia/Shanghai")).toString()));
  assertEquals("LAST_ADMIN", blocked.path("code").asText());
  assertEquals("SIGNED", call(200, "GET", path, admin, null).path("status").asText());
  assertEquals(1, call(200, "GET", path + "/history", admin, null).size());
  assertEquals("ACTIVE", db.one("SELECT status FROM users WHERE id=?", admin).get("status"));
  call(200, "GET", "/auth/me", admin, null);
 }

 @Test void revisionAndRenewalSwitchReminderDatesAndPreserveSignedHistory() throws Exception {
  LocalDate today = LocalDate.now(ZoneId.of("Asia/Shanghai"));
  String original = attachment(admin);
  var create = command(original);
  create.put("monthlySalary", "8000");
  String id = call(200, "POST", "/hr/contracts", admin, create).path("id").asText();
  String path = "/hr/contracts/" + id;
  assertEquals(1, reminders.scan(today, company));
  messages.deliverNow();
  assertEquals(1, call(200, "GET", "/hr/reminders", admin, null).at("/0/version").asInt());

  call(200, "PUT", "/hr/employees/" + employee + "/salary", admin, Map.of("version", 1, "monthlySalary", "9000"));
  String revisedOriginal = attachment(admin);
  var revise = command(revisedOriginal);
  revise.put("version", 1);
  revise.put("endsOn", today.plusDays(55).toString());
  var revised = call(200, "PUT", path, admin, revise);
  assertEquals("8000.00", revised.path("monthlySalary").asText());
  assertEquals("9000.00", call(200, "GET", "/admin/console/employees/" + employee + "/archive", admin, null).path("salary").asText());
  var revisedReminder = call(200, "GET", "/hr/reminders", admin, null);
  assertEquals(1, revisedReminder.size());
  assertEquals(2, revisedReminder.at("/0/version").asInt());
  assertEquals(today.plusDays(55).toString(), revisedReminder.at("/0/ends_on").asText());
  assertEquals(0, reminders.scan(today.minusDays(6), company));
  assertEquals(1, reminders.scan(today.minusDays(5), company));
  messages.deliverNow();
  assertEquals(revisedReminder, call(200, "GET", "/hr/reminders", admin, null));

  String renewedOriginal = attachment(admin);
  var renew = command(renewedOriginal);
  renew.put("version", 2);
  renew.put("startsOn", today.plusDays(56).toString());
  renew.put("endsOn", today.plusDays(55).toString());
  call(400, "POST", path + "/renew", admin, renew);
  renew.put("startsOn", today.plusDays(55).toString());
  call(400, "POST", path + "/renew", admin, renew);
  renew.put("endsOn", today.plusDays(95).toString());
  renew.put("startsOn", today.plusDays(56).toString());
  renew.put("monthlySalary", "9500");
  renew.put("attachmentId", revisedOriginal);
  call(400, "POST", path + "/renew", admin, renew);
  renew.put("attachmentId", renewedOriginal);
  call(403, "POST", path + "/renew", employee, renew);
  var renewed = call(200, "POST", path + "/renew", admin, renew);
  assertEquals(3, renewed.path("version").asInt());
  assertEquals(today.plusDays(95).toString(), renewed.path("ends_on").asText());
  call(409, "POST", path + "/renew", admin, renew);
  assertEquals("9500.00", call(200, "GET", "/admin/console/employees/" + employee + "/archive", admin, null).path("salary").asText());
  assertEquals(0, call(200, "GET", "/hr/reminders", admin, null).size());
  assertEquals(1, reminders.scan(today.plusDays(35), company));
  assertEquals(0, reminders.scan(today.plusDays(35), company));
  messages.deliverNow();
  assertEquals(0, call(200, "GET", "/hr/reminders", admin, null).size());
  assertEquals(1, db.count("""
    SELECT count(*) FROM notifications
    WHERE object_id=? AND type='CONTRACT_EXPIRY' AND body->>'version'='3' AND body->>'days'='60'
    """, id));
  assertEquals(List.of(original, revisedOriginal, renewedOriginal), db.rows(
    "SELECT original_id FROM employee_contract_versions WHERE contract_id=? ORDER BY version", id)
    .stream().map(row -> Db.str(row, "original_id")).toList());
  assertEquals(1, db.count("SELECT count(*) FROM audit_records WHERE object_id=? AND type='CONTRACT_RENEWED'", id));
 }

 @Test void salaryVersionFollowsContractAndProfileEdits() throws Exception {
  var b=command(attachment(admin));b.put("monthlySalary","8000");
  var created=call(200,"POST","/hr/contracts",admin,b);
  assertEquals("8000.00",created.path("monthlySalary").asText());
  assertEquals("8000.00",call(200,"GET","/hr/contracts?employeeId="+employee+"&limit=1",admin,null).at("/items/0/monthlySalary").asText());
  var archive=call(200,"GET","/admin/console/employees/"+employee+"/archive",admin,null);
  assertEquals("8000.00",archive.path("salary").asText());assertEquals(1,archive.path("salaryVersion").asInt());
  for(String invalid:List.of("abc","-1","1.234"))call(400,"PUT","/hr/employees/"+employee+"/salary",admin,Map.of("version",1,"monthlySalary",invalid));
  var manual=call(200,"PUT","/hr/employees/"+employee+"/salary",admin,Map.of("version",1,"monthlySalary","9000.50"));
  assertEquals("9000.50",manual.path("monthlySalary").asText());assertEquals(2,manual.path("version").asInt());
  call(409,"PUT","/hr/employees/"+employee+"/salary",admin,Map.of("version",1,"monthlySalary","9100"));
  String contractId=created.path("id").asText();
  var revise=new HashMap<>(b);revise.put("version",1);revise.put("title","修订劳动合同");revise.put("monthlySalary","9500.25");
  revise.put("attachmentId",attachment(admin));
  var revised=call(200,"PUT","/hr/contracts/"+contractId,admin,revise);
  assertEquals("9500.25",revised.path("monthlySalary").asText());
  assertEquals("9500.25",call(200,"GET","/hr/contracts?employeeId="+employee+"&limit=1",admin,null).at("/items/0/monthlySalary").asText());
  archive=call(200,"GET","/admin/console/employees/"+employee+"/archive",admin,null);
  assertEquals("9500.25",archive.path("salary").asText());assertEquals(3,archive.path("salaryVersion").asInt());
  revise.put("version",2);revise.remove("monthlySalary");revise.put("attachmentId",attachment(admin));
  call(200,"PUT","/hr/contracts/"+contractId,admin,revise);
  archive=call(200,"GET","/admin/console/employees/"+employee+"/archive",admin,null);
  assertEquals("9500.25",archive.path("salary").asText());assertEquals(3,archive.path("salaryVersion").asInt());
  assertEquals(3,db.count("SELECT count(*) FROM employee_salary_versions WHERE company_id=? AND employee_id=?",company,employee));
 }
}
