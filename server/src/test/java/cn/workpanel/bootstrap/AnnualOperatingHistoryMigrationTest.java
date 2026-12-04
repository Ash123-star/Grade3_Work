package cn.workpanel.bootstrap;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Real PostgreSQL checks for the opt-in operating fixtures, including rollback and privacy boundaries. */
class AnnualOperatingHistoryMigrationTest {
    private final DriverManagerDataSource source = new DriverManagerDataSource(
            System.getenv("DB_URL"), System.getenv("DB_USER"), System.getenv("DB_PASSWORD"));
    private final JdbcTemplate jdbc = new JdbcTemplate(source);

    @Test void upgradesExistingAnnualDataWithLinkedHistoryAndReplaysWithoutChanges() {
        String schema = createSchema();
        String s = schema + ".";
        try {
            annual(schema, "6").migrate();
            jdbc.update("INSERT INTO " + s + "customers(id,company_id,kind,name,external_id,phone) VALUES "
                    + "('old-local-customer','annual-cm','INDIVIDUAL','林悦（演示）','local-ui-preview-01','13900001111'),"
                    + "('user-entered-customer','annual-cm','ENTERPRISE','人工维护客户',NULL,'13900002222')");
            var passwords = jdbc.queryForList("SELECT id,password_hash FROM " + s + "users ORDER BY id");
            int oldLogs = count(s, "daily_logs");
            assertEquals(3, annual(schema, null).migrate().migrationsExecuted);
            assertEquals(38, count(s, "customers"));
            assertEquals("林悦", jdbc.queryForObject("SELECT name FROM " + s + "customers WHERE id='old-local-customer'", String.class));
            assertEquals("13900001111", jdbc.queryForObject("SELECT phone FROM " + s + "customers WHERE id='old-local-customer'", String.class));
            assertNull(jdbc.queryForObject("SELECT owner_id FROM " + s + "customers WHERE id='user-entered-customer'", String.class));
            assertEquals(0, number("SELECT count(*) FROM " + s + "users u WHERE company_id='annual-cm' AND status='ACTIVE' AND role<>'FOUNDER' AND "
                    + "(SELECT count(*) FROM " + s + "customers c WHERE c.owner_id=u.id)<2"));
            assertEquals(0, number("SELECT count(*) FROM " + s + "customers c WHERE c.id LIKE 'annual-ops-%' AND ("
                    + "NOT EXISTS(SELECT 1 FROM " + s + "customer_progress p WHERE p.customer_id=c.id) OR "
                    + "NOT EXISTS(SELECT 1 FROM " + s + "customer_entry_grants g WHERE g.customer_id=c.id AND g.recipient_id=c.owner_id))"));
            assertEquals(37 * 8, count(s, "customer_progress"));
            assertEquals(37 * 4 + 9, count(s, "offline_deliveries"));
            assertEquals(37 * 4, count(s, "commerce_orders"));
            assertEquals(36, number("SELECT count(*) FROM " + s + "customer_benefits WHERE valid_to='2026-07-31'"));
            assertEquals(6, number("SELECT count(*) FROM " + s + "customer_benefits WHERE status='DISABLED'"));
            assertEquals(0, number("SELECT count(*) FROM " + s + "customer_benefit_redemptions r JOIN " + s
                    + "customer_benefits b ON b.id=r.benefit_id WHERE r.remaining_at_redemption<>b.max_uses-r.used_at_redemption"));
            assertEquals(0, number("SELECT count(*) FROM " + s + "offline_deliveries WHERE business_date>'2026-12-04' AND (activity_status<>'SCHEDULED' OR delivery_status<>'PENDING')"));
            assertEquals(0, number("SELECT count(*) FROM " + s + "customer_entry_grants g JOIN " + s + "users u ON u.id=g.recipient_id WHERE u.status<>'ACTIVE' OR u.company_id<>g.company_id"));
            assertEquals(0, number("SELECT count(*) FROM " + s + "hr_grants g JOIN " + s + "users u ON u.id=g.user_id WHERE g.access<>'NONE' AND u.role='EMPLOYEE'"));
            assertEquals(number("SELECT count(*) FROM " + s + "users WHERE company_id='annual-cm' AND status='ACTIVE'"), count(s, "employee_contracts"));
            assertEquals(count(s, "employee_contracts") * 2, count(s, "employee_contract_versions"));
            assertEquals(0, number("SELECT count(*) FROM " + s + "attachments WHERE id LIKE '%-ops-%' AND (octet_length(data)=0 OR size_bytes<>octet_length(data) OR file_hash<>encode(sha256(data),'hex'))"));
            assertTrue(count(s, "daily_logs") > oldLogs);
            assertEquals(0, number("SELECT count(*) FROM " + s + "daily_logs l JOIN " + s + "users u ON u.id=l.owner_id WHERE l.id LIKE '%-ops-log-%' AND (l.business_date>'2026-12-04' OR l.business_date<u.employment_start_date OR (l.business_date='2026-12-04' AND l.submitted))"));
            assertEquals(0, number("SELECT count(*) FROM " + s + "daily_logs l WHERE l.id LIKE '%-ops-log-%' AND NOT EXISTS (SELECT 1 FROM " + s + "log_tasks t WHERE t.log_id=l.id)"));
            assertEquals(passwords, jdbc.queryForList("SELECT id,password_hash FROM " + s + "users ORDER BY id"));
            int customers = count(s, "customers"), logs = count(s, "daily_logs"), events = count(s, "task_events");
            assertEquals(0, annual(schema, null).migrate().migrationsExecuted);
            assertEquals(customers, count(s, "customers"));
            assertEquals(logs, count(s, "daily_logs"));
            assertEquals(events, count(s, "task_events"));
        } finally { jdbc.execute("DROP SCHEMA " + schema + " CASCADE"); }
    }

    @Test void conflictingCustomerRollsBackWholeOperatingMigration() {
        String schema = createSchema();
        String s = schema + ".";
        try {
            annual(schema, "6").migrate();
            jdbc.update("INSERT INTO " + s + "customers(id,company_id,kind,name) VALUES ('annual-ops-c36','annual-cm','INDIVIDUAL','已有客户')");
            int logs = count(s, "daily_logs");
            assertThrows(FlywayException.class, () -> annual(schema, null).migrate());
            assertEquals(1, count(s, "customers"));
            assertEquals("已有客户", jdbc.queryForObject("SELECT name FROM " + s + "customers WHERE id='annual-ops-c36'", String.class));
            assertEquals(0, count(s, "customer_progress"));
            assertEquals(0, count(s, "employee_contracts"));
            assertEquals(logs, count(s, "daily_logs"));
            assertEquals(0, number("SELECT count(*) FROM " + s + "flyway_annual2026_history WHERE version IN ('7','8') AND success"));
        } finally { jdbc.execute("DROP SCHEMA " + schema + " CASCADE"); }
    }

    private int count(String s, String table) { return number("SELECT count(*) FROM " + s + table); }
    private int number(String sql) { return jdbc.queryForObject(sql, Integer.class); }
    private String createSchema() {
        String schema = "operating_" + UUID.randomUUID().toString().replace("-", "");
        jdbc.execute("CREATE SCHEMA " + schema);
        Flyway.configure().dataSource(source).schemas(schema).defaultSchema(schema).load().migrate();
        return schema;
    }
    private Flyway annual(String schema, String target) {
        var config = Flyway.configure().dataSource(source).schemas(schema).defaultSchema(schema)
                .locations("classpath:db/scenario-annual2026").table("flyway_annual2026_history")
                .placeholders(Map.of("scenarioPasswordHash", "test-only-hash"));
        if (target != null) config.target(target);
        return ScenarioDataBootstrap.annualMigrations(config);
    }
}
