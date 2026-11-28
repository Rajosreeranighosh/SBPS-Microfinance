package bd.uoms.server.integration;

import bd.uoms.server.api.SyncBatchRequest;
import bd.uoms.server.api.SyncBatchResponse;
import bd.uoms.server.api.SyncEventRequest;
import bd.uoms.server.service.SyncIngestService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class PostgreSQLSyncIngestIntegrationTest {
    private static JdbcTemplate jdbc;
    private static SyncIngestService service;
    private static TransactionTemplate transactions;
    private static final ObjectMapper MAPPER = new ObjectMapper().findAndRegisterModules();

    @BeforeAll
    static void initializeDatabase() {
        String url = System.getenv("UOMS_IT_DATABASE_URL");
        Assumptions.assumeTrue(url != null && !url.isBlank(),
            "Set UOMS_IT_DATABASE_URL to enable PostgreSQL integration tests");
        String user = System.getenv().getOrDefault("UOMS_IT_DATABASE_USER", "uoms");
        String password = System.getenv().getOrDefault("UOMS_IT_DATABASE_PASSWORD", "uoms-test-password");
        Flyway.configure().dataSource(url, user, password)
            .locations("filesystem:../database/migrations").load().migrate();

        DriverManagerDataSource dataSource = new DriverManagerDataSource(url, user, password);
        jdbc = new JdbcTemplate(dataSource);
        service = new SyncIngestService(jdbc, MAPPER);
        transactions = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
    }

    @Test
    void retriesOfSameEventAreIdempotentAndChangedPayloadCreatesConflict() throws Exception {
        Fixture f = fixture();
        UUID memberId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        Instant occurredAt = Instant.parse("2026-11-28T02:00:00Z");
        SyncEventRequest original = memberEvent(f, eventId, memberId, occurredAt, "MEM-IT-1", "Integration Member");
        Jwt jwt = token(f);

        SyncBatchResponse first = transactions.execute(status ->
            service.ingest(jwt, new SyncBatchRequest(List.of(original))));
        SyncBatchResponse retry = transactions.execute(status ->
            service.ingest(jwt, new SyncBatchRequest(List.of(original))));

        assertEquals("APPLIED", first.results().get(0).status());
        assertEquals("APPLIED", retry.results().get(0).status(),
            "An identical retry should report the already-applied state");
        assertEquals(1, jdbc.queryForObject(
            "SELECT count(*) FROM server_members WHERE organization_id=? AND id=?",
            Integer.class, f.org(), memberId));
        assertEquals(1, jdbc.queryForObject(
            "SELECT count(*) FROM sync_events WHERE organization_id=? AND event_id=?",
            Integer.class, f.org(), eventId));

        SyncEventRequest changed = memberEvent(f, eventId, memberId, occurredAt, "MEM-IT-1", "Altered Member Name");
        SyncBatchResponse conflict = transactions.execute(status ->
            service.ingest(jwt, new SyncBatchRequest(List.of(changed))));

        assertEquals("CONFLICT", conflict.results().get(0).status(),
            "Reusing an event ID with changed content must be a conflict");
        assertEquals(1, jdbc.queryForObject(
            "SELECT count(*) FROM server_members WHERE organization_id=? AND id=?",
            Integer.class, f.org(), memberId));
        assertEquals(1, jdbc.queryForObject(
            "SELECT count(*) FROM sync_conflicts WHERE organization_id=? AND event_id=? AND conflict_code='IDEMPOTENCY_KEY_PAYLOAD_MISMATCH' AND status='OPEN'",
            Integer.class, f.org(), eventId));
    }

    @Test
    void concurrentIdenticalDeliveryCreatesOnlyOneAcceptedEvent() throws Exception {
        Fixture f = fixture();
        UUID memberId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        SyncEventRequest event = memberEvent(f, eventId, memberId,
            Instant.parse("2026-11-28T02:20:00Z"), "MEM-IT-CONCURRENT", "Concurrent Member");
        Jwt jwt = token(f);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<SyncBatchResponse> first = pool.submit(() -> {
                ready.countDown();
                if (!start.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Start barrier timed out");
                return transactions.execute(status -> service.ingest(jwt, new SyncBatchRequest(List.of(event))));
            });
            Future<SyncBatchResponse> second = pool.submit(() -> {
                ready.countDown();
                if (!start.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Start barrier timed out");
                return transactions.execute(status -> service.ingest(jwt, new SyncBatchRequest(List.of(event))));
            });

            assertTrue(ready.await(10, TimeUnit.SECONDS), "Both workers should be ready");
            start.countDown();
            assertEquals("APPLIED", first.get(30, TimeUnit.SECONDS).results().get(0).status());
            assertEquals("APPLIED", second.get(30, TimeUnit.SECONDS).results().get(0).status());
        } finally {
            pool.shutdownNow();
        }

        assertEquals(1, jdbc.queryForObject(
            "SELECT count(*) FROM sync_events WHERE organization_id=? AND event_id=?",
            Integer.class, f.org(), eventId));
        assertEquals(1, jdbc.queryForObject(
            "SELECT count(*) FROM server_members WHERE organization_id=? AND id=?",
            Integer.class, f.org(), memberId));
    }

    @Test
    void rejectedBatchRollsBackEarlierAcceptedEvent() throws Exception {
        Fixture f = fixture();
        UUID memberId = UUID.randomUUID();
        UUID firstEventId = UUID.randomUUID();
        SyncEventRequest first = memberEvent(f, firstEventId, memberId,
            Instant.parse("2026-11-28T02:10:00Z"), "MEM-IT-ROLLBACK", "Must Roll Back");

        UUID unauthorizedBranch = UUID.randomUUID();
        SyncEventRequest outsideScope = new SyncEventRequest(
            UUID.randomUUID(), f.device(), f.org(), unauthorizedBranch, "MEMBER",
            UUID.randomUUID(), "MEMBER_CREATED", 1, Instant.parse("2026-11-28T02:11:00Z"),
            MAPPER.readTree("{\"id\":\"" + UUID.randomUUID() + "\",\"memberNumber\":\"OUTSIDE\",\"nameBn\":\"Outside\"}")
        );

        assertThrows(ResponseStatusException.class, () ->
            transactions.execute(status -> service.ingest(token(f),
                new SyncBatchRequest(List.of(first, outsideScope)))));

        assertEquals(0, jdbc.queryForObject(
            "SELECT count(*) FROM sync_events WHERE organization_id=? AND event_id=?",
            Integer.class, f.org(), firstEventId));
        assertEquals(0, jdbc.queryForObject(
            "SELECT count(*) FROM server_members WHERE organization_id=? AND id=?",
            Integer.class, f.org(), memberId));
    }

    private static SyncEventRequest memberEvent(
        Fixture f, UUID eventId, UUID memberId, Instant occurredAt, String number, String name
    ) {
        var payload = MAPPER.createObjectNode()
            .put("id", memberId.toString())
            .put("memberNumber", number)
            .put("nameBn", name);
        return new SyncEventRequest(eventId, f.device(), f.org(), f.branch(), "MEMBER",
            memberId, "MEMBER_CREATED", 1, occurredAt, payload);
    }

    private static Jwt token(Fixture f) {
        Instant now = Instant.now();
        return Jwt.withTokenValue("integration-test-token").header("alg", "none")
            .claim("organization_id", f.org().toString())
            .claim("user_id", f.user().toString())
            .claim("device_id", f.device().toString())
            .claim("branch_ids", List.of(f.branch().toString()))
            .issuedAt(now).expiresAt(now.plusSeconds(600)).build();
    }

    private static Fixture fixture() {
        UUID org = UUID.randomUUID();
        UUID branch = UUID.randomUUID();
        UUID user = UUID.randomUUID();
        UUID device = UUID.randomUUID();
        jdbc.update("INSERT INTO organizations(id,code,name_bn) VALUES (?,?,?)",
            org, "IT-" + org, "Integration organization");
        jdbc.update("INSERT INTO branches(id,organization_id,code,name_bn) VALUES (?,?,?,?)",
            branch, org, "BR-" + branch, "Integration branch");
        jdbc.update("INSERT INTO app_users(id,organization_id,username,display_name,password_hash) VALUES (?,?,?,?,?)",
            user, org, "user-" + user, "Integration user", "test-hash");
        jdbc.update("INSERT INTO user_branch_roles(organization_id,user_id,branch_id,role_code) VALUES (?,?,?,'BRANCH_MANAGER')",
            org, user, branch);
        jdbc.update("INSERT INTO registered_devices(id,organization_id,user_id,status) VALUES (?,?,?,'ACTIVE')",
            device, org, user);
        return new Fixture(org, branch, user, device);
    }

    private record Fixture(UUID org, UUID branch, UUID user, UUID device) {}
}
