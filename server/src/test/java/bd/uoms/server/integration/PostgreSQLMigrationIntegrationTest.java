package bd.uoms.server.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
                assertEquals(15, result.getInt(1), "Expected V001 through V015 to be applied");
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
}
