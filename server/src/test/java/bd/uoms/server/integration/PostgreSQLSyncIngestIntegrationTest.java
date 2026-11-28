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

import java.sql.Timestamp;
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
    void concurrentExpensesCannotOverdrawBranchCashAndKeepJournalsBalanced() throws Exception {
        Fixture f = fixture();
        UUID cashAccount = UUID.randomUUID();
        jdbc.update("""
            INSERT INTO server_ledger_accounts
              (id,organization_id,branch_id,account_code,account_name,account_class,balance_paisa)
            VALUES (?, ?, ?, 'CASH_ON_HAND', 'Cash on hand', 'ASSET', 10000)
            """, cashAccount, f.org(), f.branch());

        SyncEventRequest firstEvent = cashExpenseEvent(f, UUID.randomUUID(), UUID.randomUUID(), "EXP-IT-1");
        SyncEventRequest secondEvent = cashExpenseEvent(f, UUID.randomUUID(), UUID.randomUUID(), "EXP-IT-2");
        Jwt jwt = token(f);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        SyncBatchResponse firstResult;
        SyncBatchResponse secondResult;
        try {
            Future<SyncBatchResponse> first = pool.submit(() -> {
                ready.countDown();
                if (!start.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Start barrier timed out");
                return transactions.execute(status -> service.ingest(jwt, new SyncBatchRequest(List.of(firstEvent))));
            });
            Future<SyncBatchResponse> second = pool.submit(() -> {
                ready.countDown();
                if (!start.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Start barrier timed out");
                return transactions.execute(status -> service.ingest(jwt, new SyncBatchRequest(List.of(secondEvent))));
            });
            assertTrue(ready.await(10, TimeUnit.SECONDS), "Both financial workers should be ready");
            start.countDown();
            firstResult = first.get(30, TimeUnit.SECONDS);
            secondResult = second.get(30, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }

        List<String> statuses = List.of(firstResult.results().get(0).status(), secondResult.results().get(0).status());
        assertEquals(1, statuses.stream().filter("APPLIED"::equals).count(),
            "Only one 7,000-poisha expense may consume a 10,000-poisha cash balance");
        assertEquals(1, statuses.stream().filter("CONFLICT"::equals).count(),
            "The competing expense must be rejected after the cash account lock is released");
        assertEquals(3000L, jdbc.queryForObject(
            "SELECT balance_paisa FROM server_ledger_accounts WHERE organization_id=? AND id=?",
            Long.class, f.org(), cashAccount));
        assertEquals(1, jdbc.queryForObject(
            "SELECT count(*) FROM server_cash_movements WHERE organization_id=? AND branch_id=?",
            Integer.class, f.org(), f.branch()));
        assertEquals(1, jdbc.queryForObject(
            "SELECT count(*) FROM server_journal_entries WHERE organization_id=? AND branch_id=? AND journal_type='EXPENSE_POSTED'",
            Integer.class, f.org(), f.branch()));
        assertEquals(7000L, jdbc.queryForObject("""
            SELECT COALESCE(SUM(l.debit_paisa),0)
            FROM server_journal_lines l
            JOIN server_journal_entries j ON j.organization_id=l.organization_id AND j.id=l.journal_entry_id
            WHERE j.organization_id=? AND j.branch_id=? AND j.journal_type='EXPENSE_POSTED'
            """, Long.class, f.org(), f.branch()));
        assertEquals(7000L, jdbc.queryForObject("""
            SELECT COALESCE(SUM(l.credit_paisa),0)
            FROM server_journal_lines l
            JOIN server_journal_entries j ON j.organization_id=l.organization_id AND j.id=l.journal_entry_id
            WHERE j.organization_id=? AND j.branch_id=? AND j.journal_type='EXPENSE_POSTED'
            """, Long.class, f.org(), f.branch()));
    }

    private static SyncEventRequest cashExpenseEvent(
        Fixture f, UUID eventId, UUID movementId, String idempotencyKey
    ) throws Exception {
        var payload = MAPPER.createObjectNode()
            .put("branchId", f.branch().toString())
            .put("movementType", "EXPENSE")
            .put("amountPoisha", 7000)
            .put("idempotencyKey", idempotencyKey)
            .put("description", "Concurrent integration expense");
        return new SyncEventRequest(eventId, f.device(), f.org(), f.branch(),
            "BRANCH_CASH_MOVEMENT", movementId, "CASH_MOVEMENT_POSTED", 1,
            Instant.parse("2026-11-28T02:30:00Z"), payload);
    }

    @Test
    void concurrentRepaymentsCannotOverAllocateOneLoanInstallment() throws Exception {
        Fixture f = fixture();
        UUID memberId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        UUID applicationId = UUID.randomUUID();
        UUID loanId = UUID.randomUUID();
        UUID disbursementEventId = UUID.randomUUID();
        UUID installmentId = UUID.randomUUID();
        UUID cashAccountId = UUID.randomUUID();
        UUID principalAccountId = UUID.randomUUID();
        Instant occurredAt = Instant.parse("2026-11-28T03:00:00Z");

        jdbc.update("""
            INSERT INTO server_members(organization_id,id,branch_id,member_number,name_bn)
            VALUES (?,?,?,?,?)
            """, f.org(), memberId, f.branch(), "MEM-REPAY-" + memberId, "Repayment integration member");
        jdbc.update("""
            INSERT INTO server_loan_products
              (organization_id,id,code,name_bn,annual_rate_basis_points,term_months)
            VALUES (?,?,?,?,0,1)
            """, f.org(), productId, "LP-" + productId, "Integration loan");
        jdbc.update("""
            INSERT INTO server_loan_applications
              (organization_id,id,branch_id,member_id,product_id,application_number,
               requested_principal_paisa,requested_term_months,approved_principal_paisa,status)
            VALUES (?,?,?,?,?,?,10000,1,10000,'DISBURSED')
            """, f.org(), applicationId, f.branch(), memberId, productId,
            "APP-" + applicationId);
        jdbc.update("""
            INSERT INTO sync_events
              (organization_id,event_id,device_id,branch_id,aggregate_type,aggregate_id,event_type,
               schema_version,payload,payload_sha256,client_occurred_at,processing_status)
            VALUES (?,?,?,?,'LOAN',?,'LOAN_DISBURSED',1,'{}'::jsonb,decode(repeat('00',32),'hex'),?,'APPLIED')
            """, f.org(), disbursementEventId, f.device(), f.branch(), loanId,
            Timestamp.from(occurredAt.minusSeconds(3600)));
        jdbc.update("""
            INSERT INTO server_loans
              (organization_id,id,branch_id,member_id,product_id,application_id,disbursement_event_id,
               loan_number,principal_paisa,installment_amount_paisa,total_interest_paisa,total_due_paisa,
               outstanding_paisa,principal_outstanding_paisa,interest_outstanding_paisa,status,disbursed_at)
            VALUES (?,?,?,?,?,?,?, ?,10000,10000,0,10000,10000,10000,0,'DISBURSED',?)
            """, f.org(), loanId, f.branch(), memberId, productId, applicationId,
            disbursementEventId, "LN-" + loanId, Timestamp.from(occurredAt.minusSeconds(3600)));
        jdbc.update("""
            INSERT INTO server_loan_installments
              (organization_id,id,branch_id,loan_id,installment_number,due_at,due_amount_paisa,
               principal_due_paisa,interest_due_paisa)
            VALUES (?,?,?,?,1,?,10000,10000,0)
            """, f.org(), installmentId, f.branch(), loanId,
            Timestamp.from(Instant.parse("2026-11-27T00:00:00Z")));
        jdbc.update("""
            INSERT INTO server_ledger_accounts
              (id,organization_id,branch_id,account_code,account_name,account_class,balance_paisa)
            VALUES (?, ?, ?, 'CASH_ON_HAND', 'Cash on hand', 'ASSET', 0),
                   (?, ?, ?, 'LOAN_PRINCIPAL_RECEIVABLE', 'Loan principal receivable', 'ASSET', 10000)
            """, cashAccountId, f.org(), f.branch(), principalAccountId, f.org(), f.branch());

        SyncEventRequest firstEvent = loanRepaymentEvent(f, loanId, installmentId, occurredAt,
            UUID.randomUUID(), "RCP-CONCURRENT-1", "REPAY-IT-1");
        SyncEventRequest secondEvent = loanRepaymentEvent(f, loanId, installmentId, occurredAt,
            UUID.randomUUID(), "RCP-CONCURRENT-2", "REPAY-IT-2");
        Jwt jwt = token(f);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        SyncBatchResponse firstResult;
        SyncBatchResponse secondResult;
        try {
            Future<SyncBatchResponse> first = pool.submit(() -> {
                ready.countDown();
                if (!start.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Start barrier timed out");
                return transactions.execute(status -> service.ingest(jwt, new SyncBatchRequest(List.of(firstEvent))));
            });
            Future<SyncBatchResponse> second = pool.submit(() -> {
                ready.countDown();
                if (!start.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Start barrier timed out");
                return transactions.execute(status -> service.ingest(jwt, new SyncBatchRequest(List.of(secondEvent))));
            });
            assertTrue(ready.await(10, TimeUnit.SECONDS), "Both repayment workers should be ready");
            start.countDown();
            firstResult = first.get(30, TimeUnit.SECONDS);
            secondResult = second.get(30, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }

        List<String> statuses = List.of(firstResult.results().get(0).status(), secondResult.results().get(0).status());
        assertEquals(1, statuses.stream().filter("APPLIED"::equals).count(),
            "Only one repayment may allocate 7,000 poisha against the same 10,000-poisha installment");
        assertEquals(1, statuses.stream().filter("CONFLICT"::equals).count(),
            "The second repayment must be rejected after the locked installment balance changes");
        assertEquals(3000L, jdbc.queryForObject(
            "SELECT outstanding_paisa FROM server_loans WHERE organization_id=? AND id=?",
            Long.class, f.org(), loanId));
        assertEquals(3000L, jdbc.queryForObject(
            "SELECT principal_outstanding_paisa FROM server_loans WHERE organization_id=? AND id=?",
            Long.class, f.org(), loanId));
        assertEquals(7000L, jdbc.queryForObject(
            "SELECT principal_paid_paisa FROM server_loan_installments WHERE organization_id=? AND id=?",
            Long.class, f.org(), installmentId));
        assertEquals("PARTIAL", jdbc.queryForObject(
            "SELECT status FROM server_loan_installments WHERE organization_id=? AND id=?",
            String.class, f.org(), installmentId));
        assertEquals(1, jdbc.queryForObject(
            "SELECT count(*) FROM server_loan_repayments WHERE organization_id=? AND loan_id=?",
            Integer.class, f.org(), loanId));
        assertEquals(1, jdbc.queryForObject(
            "SELECT count(*) FROM server_loan_repayment_allocations WHERE organization_id=? AND loan_id=?",
            Integer.class, f.org(), loanId));
        assertEquals(7000L, jdbc.queryForObject("""
            SELECT COALESCE(SUM(l.debit_paisa),0)
            FROM server_journal_lines l JOIN server_journal_entries j
              ON j.organization_id=l.organization_id AND j.id=l.journal_entry_id
            WHERE j.organization_id=? AND j.branch_id=? AND j.journal_type='LOAN_REPAYMENT'
            """, Long.class, f.org(), f.branch()));
        assertEquals(7000L, jdbc.queryForObject("""
            SELECT COALESCE(SUM(l.credit_paisa),0)
            FROM server_journal_lines l JOIN server_journal_entries j
              ON j.organization_id=l.organization_id AND j.id=l.journal_entry_id
            WHERE j.organization_id=? AND j.branch_id=? AND j.journal_type='LOAN_REPAYMENT'
            """, Long.class, f.org(), f.branch()));
        assertEquals(7000L, jdbc.queryForObject(
            "SELECT balance_paisa FROM server_ledger_accounts WHERE organization_id=? AND id=?",
            Long.class, f.org(), cashAccountId));
        assertEquals(3000L, jdbc.queryForObject(
            "SELECT balance_paisa FROM server_ledger_accounts WHERE organization_id=? AND id=?",
            Long.class, f.org(), principalAccountId));
    }

    private static SyncEventRequest loanRepaymentEvent(
        Fixture f, UUID loanId, UUID installmentId, Instant occurredAt,
        UUID repaymentId, String receiptNumber, String idempotencyKey
    ) {
        var payload = MAPPER.createObjectNode()
            .put("repaymentId", repaymentId.toString())
            .put("loanId", loanId.toString())
            .put("receiptNumber", receiptNumber)
            .put("idempotencyKey", idempotencyKey)
            .put("amountPoisha", 7000)
            .put("allowAdvancePayment", false);
        payload.putArray("allocations").addObject()
            .put("installmentId", installmentId.toString())
            .put("installmentNumber", 1)
            .put("principalPoisha", 7000)
            .put("interestPoisha", 0);
        return new SyncEventRequest(UUID.randomUUID(), f.device(), f.org(), f.branch(),
            "LOAN_REPAYMENT", repaymentId, "REPAYMENT_POSTED", 1, occurredAt, payload);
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
