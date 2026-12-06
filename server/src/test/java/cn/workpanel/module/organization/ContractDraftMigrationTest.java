package cn.workpanel.module.organization;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class ContractDraftMigrationTest {
    @Test void v57BackfillAndLaterActivationPreserveOldRecords() {
        String schema = "draft_upgrade_" + UUID.randomUUID().toString().replace("-", "");
        var source = new DriverManagerDataSource(System.getenv("DB_URL"),System.getenv("DB_USER"),System.getenv("DB_PASSWORD"));
        var scoped = new DriverManagerDataSource(source.getUrl() + (source.getUrl().contains("?")?"&":"?") +
            "currentSchema=" + schema, source.getUsername(), source.getPassword());
        var db = new JdbcTemplate(scoped);
        try {
            Flyway.configure().dataSource(source).schemas(schema).defaultSchema(schema).target("57").load().migrate();
            for (var id : new String[]{"active","archived","pending","disabled"}) {
                String status = id.equals("pending") ? "PENDING" : id.equals("disabled") ? "DISABLED" : "ACTIVE";
                db.update("""
                    INSERT INTO users(id,company_id,account,password_hash,phone,name,role,status)
                    VALUES (?,'default',?,'test',?,?,'EMPLOYEE',?)
                    """,id,id,"test-"+id,id,status);
            }
            db.update("""
                INSERT INTO attachments(id,company_id,owner_id,filename,content_type,data)
                VALUES ('signed-file','default','archived','old.pdf','application/pdf','')
                """);
            db.update("""
                INSERT INTO employee_contracts(id,company_id,employee_id,title,starts_on,ends_on,attachment_id,created_by)
                VALUES ('old','default','archived','历史记录','2024-01-01','2025-01-01','signed-file','archived')
                """);
            Flyway.configure().dataSource(source).schemas(schema).defaultSchema(schema).target("58").load().migrate();
            assertEquals(1,db.queryForObject("SELECT count(*) FROM employee_contract_drafts WHERE employee_id IN ('active','archived','pending','disabled')",Integer.class));
            assertEquals("active",db.queryForObject("SELECT fields->>'employee' FROM employee_contract_drafts WHERE employee_id='active'",String.class));
            db.update("UPDATE users SET status='ACTIVE' WHERE id='pending'");
            db.execute("SELECT ensure_initial_contract_draft('default','pending')");
            db.execute("SELECT ensure_initial_contract_draft('default','archived')");
            assertEquals(1,db.queryForObject("SELECT count(*) FROM employee_contract_draft_versions WHERE employee_id='pending'",Integer.class));
            assertEquals(0,db.queryForObject("SELECT count(*) FROM employee_contract_drafts WHERE employee_id IN ('archived','disabled')",Integer.class));
            assertEquals("signed-file",db.queryForObject("SELECT attachment_id FROM employee_contracts WHERE id='old' AND version=1",String.class));
        } finally {
            new JdbcTemplate(source).execute("DROP SCHEMA IF EXISTS "+schema+" CASCADE");
        }
    }
}
