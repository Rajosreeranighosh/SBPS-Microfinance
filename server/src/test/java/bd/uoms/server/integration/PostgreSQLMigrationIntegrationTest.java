package bd.uoms.server.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Set;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * Runs the complete migration chain against a real PostgreSQL instance.
 * The test is skipped for local unit-test runs unless UOMS_IT_DATABASE_URL is set.
 */
class PostgreSQLMigrationIntegrationTest {
    @Test
    void allMigrationsApplyAndCriticalSchemaObjectsExist() throws Exception {
        String url = System.getenv("UOMS_IT_DATABASE_URL");
        Assumptions.assumeTrue(url != null && !url.isBlank(),
                "Set UOMS_IT_DATABASE_URL to enable PostgreSQL integration tests");
        String user = System.getenv().getOrDefault("UOMS_IT_DATABASE_USER", "uoms");
        String password = System.getenv().getOrDefault("UOMS_IT_DATABASE_PASSWORD", "uoms-test-password");

        Flyway.configure()
                .dataSource(url, user, password)
                .locations("filesystem:../database/migrations")
                .load()
                .migrate();

        try (Connection connection = DriverManager.getConnection(url, user, password);
             Statement statement = connection.createStatement()) {
            try (ResultSet result = statement.executeQuery(
                    "SELECT count(*) FROM flyway_schema_history WHERE success = TRUE")) {
                result.next();
                assertEquals(17, result.getInt(1), "Expected V001 through V017 to be applied");
            }

            Set<String> requiredTables = Set.of(
                    "organizations", "branches", "sync_events",
                    "server_ledger_accounts", "server_journal_entries",
                    "server_journal_lines", "server_cash_movements",
                    "server_cash_day_closings");
            for (String table : requiredTables) {
                try (ResultSet result = statement.executeQuery(
                        "SELECT to_regclass('public." + table + "')")) {
                    assertTrue(result.next() && result.getString(1) != null,
                            "Missing migrated table: " + table);
                }
            }

            Set<String> requiredTakaColumns = Set.of(
                    "server_journal_lines.debit_taka",
                    "server_journal_lines.credit_taka",
                    "server_ledger_accounts.balance_taka",
                    "server_cash_movements.amount_taka",
                    "server_cash_day_closings.variance_taka");
            for (String qualifiedColumn : requiredTakaColumns) {
                String[] parts = qualifiedColumn.split("\\.");
                try (ResultSet result = statement.executeQuery(
                        "SELECT to_regclass('public." + parts[0] + "') IS NOT NULL AND EXISTS (" +
                        "SELECT 1 FROM information_schema.columns WHERE table_schema='public' " +
                        "AND table_name='" + parts[0] + "' AND column_name='" + parts[1] + "')")) {
                    assertTrue(result.next() && result.getBoolean(1),
                            "Missing Taka migration column: " + qualifiedColumn);
                }
            }

            try (ResultSet result = statement.executeQuery("""
                    SELECT data_type
                    FROM information_schema.columns
                    WHERE table_schema = 'public'
                      AND table_name = 'sync_events'
                      AND column_name = 'payload'
                    """)) {
                assertTrue(result.next());
                assertEquals("jsonb", result.getString(1), "Sync payload must remain JSONB");
            }

            try (ResultSet result = statement.executeQuery("""
                    SELECT count(*)
                    FROM pg_indexes
                    WHERE schemaname = 'public'
                      AND indexname IN (
                        'sync_events_branch_sequence_idx',
                        'server_journal_entries_branch_date_idx',
                        'server_cash_day_closings_branch_date_idx'
                      )
                    """)) {
                result.next();
                assertEquals(3, result.getInt(1), "Critical paging and reconciliation indexes must exist");
            }
        }
    }

    @Test
    void postgresEnforcesLedgerAndCashCloseIntegrityConstraints() throws Exception {
        String url = System.getenv("UOMS_IT_DATABASE_URL");
        Assumptions.assumeTrue(url != null && !url.isBlank(),
                "Set UOMS_IT_DATABASE_URL to enable PostgreSQL integration tests");
        String user = System.getenv().getOrDefault("UOMS_IT_DATABASE_USER", "uoms");
        String password = System.getenv().getOrDefault("UOMS_IT_DATABASE_PASSWORD", "uoms-test-password");
        Flyway.configure().dataSource(url, user, password)
                .locations("filesystem:../database/migrations").load().migrate();

        java.util.UUID org = java.util.UUID.randomUUID();
        java.util.UUID branch = java.util.UUID.randomUUID();
        java.util.UUID actor = java.util.UUID.randomUUID();
        java.util.UUID device = java.util.UUID.randomUUID();
        java.util.UUID event = java.util.UUID.randomUUID();
        java.util.UUID debitAccount = java.util.UUID.randomUUID();
        java.util.UUID creditAccount = java.util.UUID.randomUUID();
        java.util.UUID journal = java.util.UUID.randomUUID();
        java.util.UUID closeEvent = java.util.UUID.randomUUID();
        java.util.UUID duplicateCloseEvent = java.util.UUID.randomUUID();
        java.util.UUID closeId = java.util.UUID.randomUUID();

        try (Connection connection = DriverManager.getConnection(url, user, password)) {
            connection.setAutoCommit(false);
            try (Statement s = connection.createStatement()) {
                s.executeUpdate("INSERT INTO organizations(id,code,name_bn) VALUES ('" + org + "','IT-" + org + "','Integration test')");
                s.executeUpdate("INSERT INTO branches(id,organization_id,code,name_bn) VALUES ('" + branch + "','" + org + "','BR-" + branch + "','Test branch')");
                s.executeUpdate("INSERT INTO app_users(id,organization_id,username,display_name,password_hash) VALUES ('" + actor + "','" + org + "','user-" + actor + "','Test user','test-hash')");
                s.executeUpdate("INSERT INTO registered_devices(id,organization_id,user_id,status) VALUES ('" + device + "','" + org + "','" + actor + "','ACTIVE')");
                s.executeUpdate("INSERT INTO sync_events(organization_id,event_id,device_id,branch_id,aggregate_type,aggregate_id,event_type,schema_version,payload,payload_sha256,client_occurred_at) VALUES ('" + org + "','" + event + "','" + device + "','" + branch + "','TEST','" + journal + "','TEST_POSTING',1,'{}'::jsonb,decode(repeat('00',32),'hex'),now())");
                s.executeUpdate("INSERT INTO server_ledger_accounts(id,organization_id,branch_id,account_code,account_name,account_class) VALUES ('" + debitAccount + "','" + org + "','" + branch + "','IT-CASH','Integration cash','ASSET')");
                s.executeUpdate("INSERT INTO server_ledger_accounts(id,organization_id,branch_id,account_code,account_name,account_class) VALUES ('" + creditAccount + "','" + org + "','" + branch + "','IT-INCOME','Integration income','INCOME')");
                s.executeUpdate("INSERT INTO server_journal_entries(id,organization_id,branch_id,event_id,journal_type,narration,occurred_at) VALUES ('" + journal + "','" + org + "','" + branch + "','" + event + "','INTEGRATION_TEST','Balanced posting',now())");
                s.executeUpdate("INSERT INTO server_journal_lines(organization_id,journal_entry_id,account_id,debit_paisa,credit_paisa) VALUES ('" + org + "','" + journal + "','" + debitAccount + "',10000,0),('" + org + "','" + journal + "','" + creditAccount + "',0,10000)");
                try (ResultSet result = s.executeQuery("SELECT debit_taka,credit_taka FROM server_journal_lines WHERE organization_id='" + org + "' AND journal_entry_id='" + journal + "' ORDER BY debit_paisa DESC")) {
                    assertTrue(result.next());
                    assertEquals(new BigDecimal("100.00"), result.getBigDecimal(1),
                            "Legacy 10000 poisha must be mirrored as ৳100.00");
                    assertEquals(new BigDecimal("0.00"), result.getBigDecimal(2));
                }
                s.executeUpdate("UPDATE server_journal_lines SET debit_paisa=12345 WHERE organization_id='" + org + "' AND journal_entry_id='" + journal + "' AND account_id='" + debitAccount + "'");
                try (ResultSet result = s.executeQuery("SELECT debit_taka FROM server_journal_lines WHERE organization_id='" + org + "' AND journal_entry_id='" + journal + "' AND account_id='" + debitAccount + "'")) {
                    assertTrue(result.next());
                    assertEquals(new BigDecimal("123.45"), result.getBigDecimal(1),
                            "Updating a legacy amount must refresh its Taka shadow");
                }
                s.executeUpdate("UPDATE server_journal_lines SET credit_paisa=12345 WHERE organization_id='" + org + "' AND journal_entry_id='" + journal + "' AND account_id='" + creditAccount + "'");
                try (ResultSet result = s.executeQuery("SELECT sum(debit_paisa),sum(credit_paisa) FROM server_journal_lines WHERE organization_id='" + org + "' AND journal_entry_id='" + journal + "'")) {
                    result.next();
                    assertEquals(result.getLong(1), result.getLong(2), "Posted journal debits must equal credits");
                }
                java.sql.Savepoint ledgerConstraint = connection.setSavepoint();
                assertThrows(java.sql.SQLException.class, () -> s.executeUpdate(
                        "INSERT INTO server_journal_lines(organization_id,journal_entry_id,account_id,debit_paisa,credit_paisa) VALUES ('" + org + "','" + journal + "','" + debitAccount + "',100,100)"),
                        "A ledger line cannot contain both debit and credit");
                connection.rollback(ledgerConstraint);

                s.executeUpdate("INSERT INTO sync_events(organization_id,event_id,device_id,branch_id,aggregate_type,aggregate_id,event_type,schema_version,payload,payload_sha256,client_occurred_at) VALUES ('" + org + "','" + closeEvent + "','" + device + "','" + branch + "','CASH_CLOSE','" + closeId + "','CASH_DAY_CLOSED',1,'{}'::jsonb,decode(repeat('11',32),'hex'),now())");
                s.executeUpdate("INSERT INTO server_cash_day_closings(organization_id,id,branch_id,event_id,business_date,opening_cash_paisa,expected_closing_paisa,counted_closing_paisa,variance_paisa,occurred_at) VALUES ('" + org + "','" + closeId + "','" + branch + "','" + closeEvent + "','2026-11-28',10000,12000,11500,-500,now())");
                s.executeUpdate("INSERT INTO sync_events(organization_id,event_id,device_id,branch_id,aggregate_type,aggregate_id,event_type,schema_version,payload,payload_sha256,client_occurred_at) VALUES ('" + org + "','" + duplicateCloseEvent + "','" + device + "','" + branch + "','CASH_CLOSE','" + java.util.UUID.randomUUID() + "','CASH_DAY_CLOSED',1,'{}'::jsonb,decode(repeat('22',32),'hex'),now())");
                java.sql.Savepoint closeConstraint = connection.setSavepoint();
                assertThrows(java.sql.SQLException.class, () -> s.executeUpdate(
                        "INSERT INTO server_cash_day_closings(organization_id,id,branch_id,event_id,business_date,opening_cash_paisa,expected_closing_paisa,counted_closing_paisa,variance_paisa,occurred_at) VALUES ('" + org + "','" + java.util.UUID.randomUUID() + "','" + branch + "','" + duplicateCloseEvent + "','2026-11-28',10000,12000,12000,0,now())"),
                        "Only one cash close per branch and business date is allowed");
                connection.rollback(closeConstraint);
                connection.rollback();
            } catch (Exception failure) {
                connection.rollback();
                throw failure;
            }
        }
    }

}
