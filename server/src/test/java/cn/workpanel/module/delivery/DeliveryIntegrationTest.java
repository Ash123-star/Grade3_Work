package cn.workpanel.module.delivery;

import cn.workpanel.support.IntegrationTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "app.admin-account=integration-admin","app.admin-password=Initial-test-password-2026",
    "app.admin-phone=13900000001","app.web-admin-account=commerce-v4","app.jobs-enabled=false"})
class DeliveryIntegrationTest extends IntegrationTestSupport {
    @Test void retiredActivityAndDeliveryRoutesCannotReadOrRegister() throws Exception {
        for(String who:List.of(admin,founder,employee,foreign)){
            for(String root:List.of("/offline-deliveries","/offline-activities","/customers/unknown/participations")){
                call(404,"GET",root,who,null);
                call(404,"POST",root,who,Map.of("title","停用入口"));
            }
            call(404,"GET","/offline-deliveries/employees",who,null);
            call(404,"POST","/offline-activities/unknown/participation",who,Map.of());
            call(404,"POST","/offline-deliveries/unknown/changes",who,Map.of());
        }
        assertEquals(0,db.count("SELECT count(*) FROM offline_deliveries WHERE company_id=?",company));
        assertEquals(0,db.count("SELECT count(*) FROM offline_activities WHERE company_id=?",company));
    }
}
