package cn.workpanel.module.management;

import cn.workpanel.support.IntegrationTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "app.admin-account=integration-admin","app.admin-password=Initial-test-password-2026",
    "app.admin-phone=13900000001","app.web-admin-account=commerce-v4","app.jobs-enabled=false"})
class ManagementIntegrationTest extends IntegrationTestSupport {
    @org.springframework.beans.factory.annotation.Autowired
    @org.springframework.beans.factory.annotation.Qualifier("requestMappingHandlerMapping")
    org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping mappings;

    @Test void retiredOperationsAreNotRegisteredEvenAsHiddenHandlers() throws Exception {
        var registered=new TreeSet<String>();
        mappings.getHandlerMethods().keySet().forEach(mapping->registered.addAll(mapping.getPatternValues()));
        var response=http.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://127.0.0.1:"+port+"/api/openapi")).build(),
            java.net.http.HttpResponse.BodyHandlers.ofString());
        assertEquals(200,response.statusCode());
        var spec=JSON.readTree(response.body());var published=new TreeSet<String>();
        spec.path("paths").fieldNames().forEachRemaining(published::add);
        for(var paths:List.of(registered,published)){
            var commerce=new TreeSet<String>();
            for(String path:paths){
                if(path.startsWith("/api/commerce/"))commerce.add(path);
                for(String prefix:List.of("/api/management","/api/admin/workspace","/api/admin/console/reviews",
                        "/api/hr/grants","/api/offline-activities","/api/offline-deliveries","/api/auth/register",
                        "/api/auth/departments","/api/organization/membership-application","/api/organization/reviewer-application",
                        "/api/ai/jobs","/api/ai-maps/edges","/api/customer-operations/handoff"))
                    assertFalse(path.equals(prefix)||path.startsWith(prefix+"/"),path);
                assertFalse(path.endsWith("/withdraw-offline"),path);
                assertFalse(path.matches("/api/customers/[^/]+/(membership|benefits|participations|service-team)(/.*)?"),path);
            }
            assertEquals(Set.of("/api/commerce/imports/member-orders/template","/api/commerce/imports/member-orders/preview",
                "/api/commerce/imports/member-orders/confirm","/api/commerce/imports/member-orders/batches/{batchId}/file"),commerce);
            assertTrue(paths.contains("/api/reviews/{id}/reviewer-candidates"));
            assertTrue(paths.contains("/api/customer-operations/members"));
            assertTrue(paths.contains("/api/hr/contracts/{id}/versions/{version}/original"));
            assertTrue(paths.contains("/api/hr/contracts/template"));
            assertTrue(paths.contains("/api/customers/imports/{id}/file"));
        }
        for(String model:List.of("Registration","MembershipApplication","Comment","ReviewerApplication","AiJobRequest","MapEdge"))
            assertFalse(spec.at("/components/schemas").has(model),model);
    }

    @Test void oldWorkspaceAndDirectManagementCannotReadAccounts() throws Exception {
        for(String root:List.of("/management","/admin/workspace/management"))
            for(String user:List.of(admin,employee,foreign))
                for(String suffix:List.of("/accounts","/accounts/"+employee,"/items","/options"))
                    call(404,"GET",root+suffix,user,null);
    }
    @Test void oldWorkspaceCannotCreateCandidatesOrPublishItems() throws Exception {
        long before=db.count("SELECT count(*) FROM review_requests WHERE company_id=?",company);
        for(String root:List.of("/management","/admin/workspace/management")){
            call(404,"POST",root+"/accounts/"+employee+"/revisions",admin,Map.of("version",1,"name","禁止写入"));
            call(404,"POST",root+"/items/revisions",admin,Map.of("version",0,"title","禁止写入"));
        }
        assertEquals(before,db.count("SELECT count(*) FROM review_requests WHERE company_id=?",company));
        assertEquals(0,db.count("SELECT count(*) FROM dashboard_items WHERE company_id=?",company));
    }
}
