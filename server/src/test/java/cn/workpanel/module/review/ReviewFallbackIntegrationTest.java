package cn.workpanel.module.review;

import cn.workpanel.support.IntegrationTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "app.admin-account=integration-admin", "app.admin-password=Initial-test-password-2026",
    "app.admin-phone=13900000001", "app.jobs-enabled=false"
})
class ReviewFallbackIntegrationTest extends IntegrationTestSupport {
    private Map<String,Object> request() throws Exception {
        return Map.of("version", 1, "reason", "后备审核测试", "name", "候选值");
    }
    private String create() throws Exception {
        return call(200, "POST", "/organization/users/" + employee + "/revisions", admin, request()).get("id").asText();
    }
    private void configure(String reviewer, int version) throws Exception {
        call(200, "PUT", "/reviews/fallback-reviewer", admin,
            Map.of("reviewerId", reviewer, "version", version, "reason", "配置后备审核人"));
    }
    private void noManager() { db.update("DELETE FROM reporting_relations WHERE employee_id=?", admin); }
    private String reviewerOf(String id) throws Exception {
        var steps = call(200, "GET", "/reviews/" + id, admin, null).get("steps");
        for (var step : steps) if ("PENDING".equals(step.path("state").asText()))
            return step.path("reviewer_id").asText();
        return "";
    }

    @Test void companyFallbackRoutesUnassignedRequestAndCanBeChanged() throws Exception {
        noManager();
        configure(leader, 0);
        String id = create();
        assertEquals(leader, reviewerOf(id));
        assertEquals(leader, call(200, "GET", "/reviews/" + id, leader, null).get("steps").get(0).get("reviewer_id").asText());
        call(403, "PUT", "/reviews/fallback-reviewer", founder,
            Map.of("reviewerId", leader, "version", 1, "reason", "越权配置"));
        call(400, "PUT", "/reviews/fallback-reviewer", admin,
            Map.of("reviewerId", employee, "version", 1, "reason", "无审核资格"));
        configure(director, 1);
        assertEquals(director, reviewerOf(id), "配置变化后同一待审申请应重新路由");
    }

    @Test void fallbackNeverSelfReviewsAndExplicitAssignmentChecksEligibility() throws Exception {
        noManager();
        configure(admin, 0);
        String self = create();
        assertEquals("", reviewerOf(self));
        assertEquals(1, db.count("SELECT count(*) FROM review_routing_incidents WHERE request_id=? AND resolved_at IS NULL", self));

        call(200, "PUT", "/reviews/fallback-reviewer", admin,
            Map.of("reviewerId", "", "version", 1, "reason", "清空后备"));
        String pending = create();
        var candidates = call(200, "GET", "/reviews/" + pending + "/reviewer-candidates", admin, null);
        assertTrue(candidates.get("items").size() > 0);
        for (var candidate : candidates.get("items")) assertNotEquals(admin, candidate.get("id").asText());
        call(403, "POST", "/reviews/" + pending + "/reviewer", admin,
            Map.of("reviewerId", admin, "expectedVersion", 1));
        call(403, "POST", "/reviews/" + pending + "/reviewer", employee,
            Map.of("reviewerId", leader, "expectedVersion", 1));
        call(200, "POST", "/reviews/" + pending + "/reviewer", admin,
            Map.of("reviewerId", leader, "expectedVersion", 1));
        assertEquals(leader, reviewerOf(pending));
        assertEquals(1, db.count("SELECT count(*) FROM review_routing_incidents WHERE request_id=? AND resolved_at IS NULL", pending));
    }

    @Test void restoredDirectManagerWinsOverExplicitFallback() throws Exception {
        noManager();
        configure(leader, 0);
        String id = create();
        assertEquals(leader, reviewerOf(id));
        db.update("INSERT INTO reporting_relations(employee_id,manager_id,company_id) VALUES (?,?,?)", admin, director, company);
        call(403, "POST", "/reviews/" + id + "/decision", leader, Map.of("approve",true,"expectedVersion",1));
        call(200, "POST", "/reviews/" + id + "/reroute", admin, Map.of());
        assertEquals(director, reviewerOf(id));
    }

    @Test void fallbackMustRemainEligibleWhenDeciding() throws Exception {
        noManager();
        configure(leader, 0);
        String id = create();
        assertEquals(leader, reviewerOf(id));
        db.update("UPDATE users SET role='EMPLOYEE' WHERE id=?", leader);
        call(403, "POST", "/reviews/" + id + "/decision", leader, Map.of("approve",true,"expectedVersion",1));
        assertEquals("PENDING", db.one("SELECT status FROM review_requests WHERE id=?",id).get("status"));
    }
}
