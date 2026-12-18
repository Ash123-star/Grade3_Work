package cn.workpanel.module.task;

import cn.workpanel.core.Db;
import cn.workpanel.support.IntegrationTestSupport;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "app.admin-account=integration-admin","app.admin-password=Initial-test-password-2026",
    "app.admin-phone=13900000001","app.jobs-enabled=false"})
class TaskManagementIntegrationTest extends IntegrationTestSupport {
    String task(int n,String participant) {
        String id=Db.id();
        db.update("INSERT INTO tasks(id,company_id,owner_id,issuer_id,title,start_at,deadline,body) VALUES (?,?,?,?,?,?,?,'{\"content\":\"私有正文\"}'::jsonb)",
            id,company,participant,leader,"分页任务"+n,Timestamp.from(Instant.parse("2026-12-16T16:00:00Z")),Timestamp.from(Instant.parse("2026-12-18T10:00:00Z").plusSeconds(n)));
        db.update("INSERT INTO task_participants(task_id,user_id,company_id) VALUES (?,?,?)",id,participant,company);
        return id;
    }
    static String encoded(String value){return URLEncoder.encode(value,StandardCharsets.UTF_8);}
    @Test void pagesAreBoundedScopedAndPersonallyPinned() throws Exception {
        var ids=new ArrayList<String>();for(int n=0;n<53;n++)ids.add(task(n,employee));
        task(100,outside);
        var first=call(200,"GET","/tasks/management",employee,null);
        assertEquals(53,first.path("total").asInt());assertEquals(50,first.path("items").size());assertEquals("50",first.path("nextCursor").asText());
        assertFalse(first.toString().contains("私有正文"));
        var last=call(200,"GET","/tasks/management?cursor=50&limit=50",employee,null);
        assertEquals(3,last.path("items").size());assertTrue(last.path("nextCursor").isNull());
        var seen=new HashSet<String>();for(var row:first.path("items"))assertTrue(seen.add(row.path("id").asText()));for(var row:last.path("items"))assertTrue(seen.add(row.path("id").asText()));
        assertEquals(53,seen.size());
        call(200,"PUT","/tasks/"+ids.getLast()+"/pin",employee,null);
        assertEquals(ids.getLast(),call(200,"GET","/tasks/management",employee,null).at("/items/0/id").asText());
        assertEquals(0,call(200,"GET","/tasks/management",foreign,null).path("total").asInt());
        call(400,"GET","/tasks/management?limit=51",employee,null);
        call(400,"GET","/tasks/management?cursor=-1",employee,null);
    }
    @Test void filtersAndOptionsUseAuthorizedRowsAndShanghaiDates() throws Exception {
        String visible=task(1,employee),hidden=task(2,outside),label=Db.id();
        db.update("INSERT INTO task_labels(id,company_id,name,category,color,creator_id) VALUES (?,?,?,'CUSTOM','#DDF1FA',?)",label,company,"研发筛选",founder);
        db.update("INSERT INTO task_label_links(company_id,task_id,label_id) VALUES (?,?,?)",company,visible,label);
        db.update("UPDATE tasks SET title='隐藏范围' WHERE id=?",hidden);
        db.update("UPDATE users SET name='分页参与人' WHERE id=?",employee);
        var options=call(200,"GET","/tasks/management/options?column="+encoded("任务名称"),employee,null);
        assertFalse(options.toString().contains("隐藏范围"));
        var filters=encoded("{\"标签\":[\"研发筛选\",\"另一项\"],\"参与人\":[\"分页参与人\"]}");
        assertEquals(1,call(200,"GET","/tasks/management?filters="+filters,employee,null).path("total").asInt());
        assertEquals(1,call(200,"GET","/tasks/management?search="+encoded("研发筛选"),employee,null).path("total").asInt());
        assertEquals(1,call(200,"GET","/tasks/management?dates="+encoded("{\"开始时间\":\"2026-12-17\"}"),employee,null).path("total").asInt());
        assertEquals(0,call(200,"GET","/tasks/management?dates="+encoded("{\"开始时间\":\"2026-12-18\"}"),employee,null).path("total").asInt());
        assertEquals(0,call(200,"GET","/tasks/management?search=%25",employee,null).path("total").asInt());
        for(String invalid:List.of("null","[]","{\"未知\":[]}","{\"标签\":12}"))call(400,"GET","/tasks/management?filters="+encoded(invalid),employee,null);
        call(400,"GET","/tasks/management?dates="+encoded("{\"截止时间\":\"不合法\"}"),employee,null);
        call(400,"GET","/tasks/management/options?column="+encoded("正文"),employee,null);
    }
    @Test void customerTaskGrantIsReadOnlyAndRevokedOrUnlinkedAccessFails() throws Exception {
        String task=task(1,outside);
        String customer=call(201,"POST","/customers",founder,Map.of("kind","INDIVIDUAL","name","任务客户")).path("id").asText();
        String label=Db.id();
        db.update("INSERT INTO task_labels(id,company_id,name,category,color,customer_id,creator_id) VALUES (?,?,?,'CUSTOM','#DDF1FA',?,?)",label,company,"任务客户",customer,founder);
        db.update("INSERT INTO task_label_links(company_id,task_id,label_id) VALUES (?,?,?)",company,task,label);
        String url="/customers/"+customer+"/tasks/"+task;
        call(404,"GET",url,employee,null);
        String grant=Db.id();
        db.update("INSERT INTO customer_share_windows(id,company_id,customer_id,recipient_id,granted_by,reason,starts_at) VALUES (?,?,?,?,?,'测试授权',now()-interval '1 minute')",grant,company,customer,employee,founder);
        db.update("INSERT INTO customer_share_items(window_id,resource) VALUES (?,?)",grant,"field:name");
        call(404,"GET",url,employee,null);
        db.update("INSERT INTO customer_share_items(window_id,resource) VALUES (?,?)",grant,"collection:tasks");
        var detail=call(200,"GET",url,employee,null);assertTrue(detail.path("readOnly").asBoolean());assertEquals(task,detail.path("id").asText());assertTrue(detail.has("events"));
        call(404,"GET","/tasks/"+task,employee,null);call(404,"PUT","/tasks/"+task+"/pin",employee,null);
        call(404,"GET",url,foreign,null);call(404,"GET","/customers/"+customer+"/tasks/missing",employee,null);
        db.update("UPDATE customer_share_windows SET ends_at=now()-interval '1 second' WHERE id=?",grant);
        call(404,"GET",url,employee,null);
        // Independent task access remains valid when only the extra customer task grant expires.
        db.update("INSERT INTO task_participants(task_id,user_id,company_id) VALUES (?,?,?)",task,employee,company);
        call(200,"GET","/tasks/"+task,employee,null);
        call(404,"GET",url,employee,null);
        db.update("UPDATE customer_share_windows SET ends_at=null WHERE id=?",grant);
        call(200,"GET",url,employee,null);
        db.update("UPDATE task_labels SET status='DISABLED' WHERE id=?",label);
        call(404,"GET",url,employee,null);
    }
}
