package cn.workpanel.support;

import java.util.UUID;
import org.springframework.test.context.DynamicPropertyRegistry;

/** Give queue consumers their own migrated tables for the life of the test context. */
public final class QueueTestSchema {
    private QueueTestSchema() {}

    public static void register(DynamicPropertyRegistry properties) {
        String schema = "it_queue_" + UUID.randomUUID().toString().replace("-", "");
        properties.add("spring.flyway.default-schema", () -> schema);
        properties.add("spring.datasource.hikari.data-source-properties.currentSchema", () -> schema);
    }
}
