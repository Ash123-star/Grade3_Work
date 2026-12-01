package cn.workpanel.module.task;

import cn.workpanel.core.Db;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "app.admin-account=integration-admin", "app.admin-password=Initial-test-password-2026",
        "app.admin-phone=13900000001", "app.deepseek-key=local-mock-only", "app.jobs-enabled=false"
})
class CalendarSummaryIntegrationTest {
    @LocalServerPort int port;
    @Autowired Db db;
    @Autowired ObjectMapper json;
    final HttpClient http = HttpClient.newHttpClient();
    final String company = "calsum-" + UUID.randomUUID();
    final String otherCompany = "other-" + company;
    final Map<String, String> ids = new HashMap<>();
    final Map<String, String> tokens = new HashMap<>();

    @BeforeEach void setup() {
        db.update("INSERT INTO companies(id,name) VALUES (?,?)", company, company);
        db.update("INSERT INTO companies(id,name) VALUES (?,?)", otherCompany, otherCompany);
        for (String who : List.of("admin", "alice", "bob", "outsider")) {
            String cid = who.equals("outsider") ? otherCompany : company;
            String uid = cid + "-" + who;
            String role = who.equals("admin") ? "ADMIN" : "EMPLOYEE";
            ids.put(who, uid);
            db.update("INSERT INTO users(id,company_id,account,password_hash,name,phone,role,status,dispatch_enabled) VALUES (?,?,?,'x',?,?,?,'ACTIVE',?)",
                    uid, cid, uid, who, "p-" + UUID.randomUUID(), role, who.equals("admin"));
            String token = UUID.randomUUID().toString();
            tokens.put(who, token);
            db.update("INSERT INTO sessions VALUES (?,?,now()+interval '1 hour')", Db.hash(token), uid);
        }
        // Seed 6 tasks for alice on 2026-11-10 (one spanning 11-10..11-12) and 1 task for outsider
        for (int i = 0; i < 6; i++) {
            String tid = UUID.randomUUID().toString();
            String start = "2026-11-10T09:00:00+08:00";
            String deadline = i == 0 ? "2026-11-12T18:00:00+08:00" : "2026-11-10T1" + (i + 1) + ":00:00+08:00";
            db.update("INSERT INTO tasks(id,company_id,issuer_id,owner_id,title,body,start_at,deadline,phase) VALUES (?,?,?,?,?,'{}'::jsonb,?::timestamptz,?::timestamptz,'RECEIVED')",
                    tid, company, ids.get("admin"), ids.get("alice"), "月视图压测任务-" + i, start, deadline);
            db.update("INSERT INTO task_participants(task_id,user_id,company_id) VALUES (?,?,?)", tid, ids.get("alice"), company);
        }
        String foreignTid = UUID.randomUUID().toString();
        db.update("INSERT INTO tasks(id,company_id,issuer_id,owner_id,title,body,start_at,deadline,phase) VALUES (?,?,?,?,?,'{}'::jsonb,'2026-11-10T09:00:00+08:00'::timestamptz,'2026-11-10T18:00:00+08:00'::timestamptz,'RECEIVED')",
                foreignTid, otherCompany, ids.get("outsider"), ids.get("outsider"), "他司保密任务");
        db.update("INSERT INTO task_participants(task_id,user_id,company_id) VALUES (?,?,?)", foreignTid, ids.get("outsider"), otherCompany);
    }

    JsonNode get(int expected, String path, String who) throws Exception {
        var req = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api" + path))
                .timeout(Duration.ofSeconds(15))
                .header("Authorization", "Bearer " + tokens.get(who))
                .GET().build();
        var resp = http.send(req, HttpResponse.BodyHandlers.ofString());
        assertEquals(expected, resp.statusCode(), resp.body());
        return json.readTree(resp.body());
    }

    @Test void aggregatesPerBusinessDayWithPreviewCapAndEnforcesScope() throws Exception {
        String from = URLEncoder.encode("2026-11-01T00:00:00+08:00", StandardCharsets.UTF_8);
        String to = URLEncoder.encode("2026-12-01T00:00:00+08:00", StandardCharsets.UTF_8);
        var adminView = get(200, "/tasks/calendar-summary?from=" + from + "&to=" + to + "&previewLimit=3", "admin");
        assertEquals(6, adminView.path("total").asInt());
        var day10 = adminView.path("days").path("2026-11-10");
        assertEquals(6, day10.path("count").asInt());
        assertEquals(3, day10.path("overflow").asInt());
        assertEquals(3, day10.path("items").size());
        // Spanning task (i == 0) appears on 11-11 and 11-12 as well
        assertEquals(1, adminView.path("days").path("2026-11-11").path("count").asInt());
        assertEquals(1, adminView.path("days").path("2026-11-12").path("count").asInt());
        assertFalse(adminView.toString().contains("他司保密任务"));

        // Bob (unrelated employee in same company) sees 0 tasks
        var bobView = get(200, "/tasks/calendar-summary?from=" + from + "&to=" + to + "&previewLimit=3", "bob");
        assertEquals(0, bobView.path("total").asInt());
        assertEquals(0, bobView.path("days").size());

        // Invalid previewLimit and unauthorized participant filter rejected
        get(400, "/tasks/calendar-summary?from=" + from + "&to=" + to + "&previewLimit=11", "admin");
        get(403, "/tasks/calendar-summary?from=" + from + "&to=" + to + "&participantId=" + ids.get("alice"), "bob");
    }
}
