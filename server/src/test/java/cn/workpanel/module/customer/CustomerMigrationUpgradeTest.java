package cn.workpanel.module.customer;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class CustomerMigrationUpgradeTest {
    private final String schema="customer_upgrade_"+UUID.randomUUID().toString().replace("-","");
    private final DriverManagerDataSource source=new DriverManagerDataSource(
        System.getenv("DB_URL"),System.getenv("DB_USER"),System.getenv("DB_PASSWORD"));
    private final JdbcTemplate sql=new JdbcTemplate(source);

    @Test void upgradeMapsEveryLegacyTierAndRejectsOldWrites(){
        flyway("65").migrate();
        for(String tier:java.util.List.of("STANDARD","SILVER","GOLD","BLACK_VIP","STRATEGIC"))
            sql.update("INSERT INTO "+schema+".customers(id,company_id,kind,name,tier) VALUES (?,'default','INDIVIDUAL',?,?)",tier,tier,tier);
        assertEquals(1,flyway("66").migrate().migrationsExecuted);
        assertEquals(4,sql.queryForObject("SELECT count(*) FROM "+schema+".customers WHERE tier='VIP'",Integer.class));
        assertEquals("NORMAL",sql.queryForObject("SELECT tier FROM "+schema+".customers WHERE id='STANDARD'",String.class));
        assertThrows(DataIntegrityViolationException.class,()->sql.update("UPDATE "+schema+".customers SET tier='GOLD'"));
        assertEquals(0,flyway("66").migrate().migrationsExecuted);
    }

    private Flyway flyway(String target) {
        return Flyway.configure().dataSource(source).schemas(schema).defaultSchema(schema).target(target).load();
    }

    @AfterEach void dropTestSchema() {
        sql.execute("DROP SCHEMA IF EXISTS "+schema+" CASCADE");
    }
    @Test void upgradesV47WithoutChangingProfiles(){
        flyway("47").migrate();
        sql.update("INSERT INTO "+schema+".customers(id,company_id,kind,name) VALUES ('keep','default','INDIVIDUAL','Keep')");
        var before=sql.queryForList("SELECT * FROM "+schema+".customers WHERE id='keep'");
        assertEquals(1,flyway("48").migrate().migrationsExecuted);flyway("48").validate();
        assertEquals(before,sql.queryForList("SELECT * FROM "+schema+".customers WHERE id='keep'"));
        assertEquals(0,sql.queryForObject("SELECT count(*) FROM "+schema+".customer_import_batches",Integer.class));
    }

    @Test void upgradesV48ThroughV51WithoutChangingLegacyProfileOrProgress() {
        flyway("48").migrate();
        sql.update("INSERT INTO "+schema+".customers(id,company_id,kind,name,version) VALUES ('keep','default','INDIVIDUAL','Keep',7)");
        sql.update("INSERT INTO "+schema+".customer_progress(id,company_id,customer_id,stage,actor_id) VALUES ('progress','default','keep','Contact','legacy-author')");
        var upgrade=flyway("51");
        assertEquals(3,upgrade.migrate().migrationsExecuted);
        upgrade.validate();
        var row=sql.queryForMap("SELECT c.name,c.kind,c.version,c.tier,p.follow_up_type,p.next_follow_up_at,c.last_follow_up_at=p.created_at AS last_matches FROM "+schema+".customers c JOIN "+schema+".customer_progress p ON p.customer_id=c.id WHERE c.id='keep'");
        assertEquals("Keep",row.get("name"));
        assertEquals("INDIVIDUAL",row.get("kind"));
        assertEquals(7,row.get("version"));
        assertEquals("STANDARD",row.get("tier"));
        assertEquals("OTHER",row.get("follow_up_type"));
        assertNull(row.get("next_follow_up_at"));
        assertEquals(true,row.get("last_matches"));
        assertEquals(0,sql.queryForObject("SELECT count(*) FROM "+schema+".commerce_import_previews",Integer.class));
    }

    @Test void upgradesV36WithoutChangingExistingRowsAndEnforcesReceiptOwnership() {
        flyway("36").migrate();
        sql.update("INSERT INTO "+schema+".companies(id,name) VALUES ('other','Keep Company')");
        var before=sql.queryForList("SELECT * FROM "+schema+".companies ORDER BY id");

        var upgrade=flyway("38");
        assertEquals(2,upgrade.migrate().migrationsExecuted);
        upgrade.validate();
        assertEquals(0,upgrade.migrate().migrationsExecuted);
        assertEquals(before,sql.queryForList("SELECT * FROM "+schema+".companies ORDER BY id"));

        seedCustomersAndBenefit();
        String insert="INSERT INTO "+schema+".customer_benefit_redemptions"+
            "(id,company_id,benefit_id,customer_id,event_key,used_at_redemption,remaining_at_redemption)"+
            " VALUES (?,?,'benefit',?,?,1,0)";
        assertEquals(1,sql.update(insert,"first","default","owner","same"));
        assertThrows(DataIntegrityViolationException.class,()->sql.update(insert,"duplicate","default","owner","same"));
        assertOwnershipViolation(()->sql.update(insert,"wrong-customer","default","different","different"));
        assertOwnershipViolation(()->sql.update(insert,"wrong-company","other","other-customer","different"));
        assertEquals(1,sql.queryForObject("SELECT count(*) FROM "+schema+".customer_benefit_redemptions",Integer.class));
    }

    @Test void upgradesV45WithoutSharingExistingCustomerData() {
        flyway("45").migrate();
        sql.update("INSERT INTO "+schema+".customers(id,company_id,kind,name,note) VALUES ('legacy-customer','default','INDIVIDUAL','Legacy','Private')");
        var before=sql.queryForList("SELECT * FROM "+schema+".customers WHERE id='legacy-customer'");
        assertEquals(1,flyway("46").migrate().migrationsExecuted);
        assertEquals(before,sql.queryForList("SELECT * FROM "+schema+".customers WHERE id='legacy-customer'"));
        assertEquals(0,sql.queryForObject("SELECT count(*) FROM "+schema+".customer_entry_grants",Integer.class));
        assertEquals(0,sql.queryForObject("SELECT count(*) FROM "+schema+".customer_entries",Integer.class));
        flyway("46").validate();
    }

    @Test void upgradesV46WithoutInventingProgressAttachments() {
        flyway("46").migrate();
        sql.update("INSERT INTO "+schema+".customers(id,company_id,kind,name) VALUES ('legacy','default','INDIVIDUAL','Legacy')");
        sql.update("INSERT INTO "+schema+".customer_progress(id,company_id,customer_id,stage,actor_id) VALUES ('progress','default','legacy','Contact','legacy-author')");
        var before=sql.queryForList("SELECT * FROM "+schema+".customer_progress");
        assertEquals(1,flyway("47").migrate().migrationsExecuted);
        assertEquals(before,sql.queryForList("SELECT * FROM "+schema+".customer_progress"));
        assertEquals(0,sql.queryForObject("SELECT count(*) FROM "+schema+".customer_progress_attachments",Integer.class));
        flyway("47").validate();
    }

    @Test void preservesLegacyRedemptionsWhenExactCountersCannotBeRecovered() {
        flyway("37").migrate();
        sql.update("INSERT INTO "+schema+".companies(id,name) VALUES ('other','Other Company')");
        seedCustomersAndBenefit();
        String table=schema+".customer_benefit_redemptions";
        sql.update("INSERT INTO "+table+"(id,company_id,benefit_id,customer_id,event_key)"+
            " VALUES ('legacy','default','benefit','owner','legacy-key')");
        var before=sql.queryForList("SELECT * FROM "+table);

        var failure=assertThrows(FlywayException.class,()->flyway("38").migrate());
        assertTrue(failure.getMessage().contains("cannot recover exact receipt counters"),failure.getMessage());
        assertEquals(before,sql.queryForList("SELECT * FROM "+table));
    }

    @Test void upgradesExistingCustomersWithoutInventingOwnersOrContacts() {
        flyway("41").migrate();
        sql.update("INSERT INTO "+schema+".companies(id,name) VALUES ('other','Other Company')");
        seedCustomersAndBenefit();

        var upgrade=flyway("45");
        assertEquals(2,upgrade.migrate().migrationsExecuted);
        upgrade.validate();
        assertEquals(0,upgrade.migrate().migrationsExecuted);
        var profile=sql.queryForMap("SELECT name,owner_id,contacts::text FROM "+schema+".customers WHERE id='owner'");
        assertEquals("Owner",profile.get("name"));
        assertNull(profile.get("owner_id"));
        assertEquals("[]",profile.get("contacts"));
        assertThrows(DataIntegrityViolationException.class,()->sql.update(
            "UPDATE "+schema+".customers SET contacts='[{\"name\":\"Contact\"}]' WHERE id='owner'"));
        assertEquals(1,sql.queryForObject("SELECT count(*) FROM "+schema+".customer_benefits WHERE id='benefit'",Integer.class));
    }

    private void seedCustomersAndBenefit() {
        sql.update("INSERT INTO "+schema+".customers(id,company_id,kind,name) VALUES"+
            " ('owner','default','INDIVIDUAL','Owner'), ('different','default','INDIVIDUAL','Different'),"+
            " ('other-customer','other','INDIVIDUAL','Other')");
        sql.update("INSERT INTO "+schema+".customer_benefits(id,company_id,customer_id,kind,name,valid_from,valid_to)"+
            " VALUES ('benefit','default','owner','ANNUAL_CARD','Annual pass',CURRENT_DATE,CURRENT_DATE)");
    }

    private static void assertOwnershipViolation(Runnable insert) {
        var failure=assertThrows(DataIntegrityViolationException.class,insert::run);
        assertTrue(failure.getMostSpecificCause().getMessage().contains("customer_redemptions_benefit_owner_fk"));
    }
}
