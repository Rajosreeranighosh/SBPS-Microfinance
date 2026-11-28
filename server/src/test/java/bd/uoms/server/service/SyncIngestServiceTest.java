package bd.uoms.server.service;

import bd.uoms.server.api.SyncBatchRequest;
import bd.uoms.server.api.SyncBatchResponse;
import bd.uoms.server.api.SyncEventRequest;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class SyncIngestServiceTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final SyncIngestService service = new SyncIngestService(jdbc, new ObjectMapper().findAndRegisterModules());

    @Test
    void acceptsAuthorizedEventAndPersistsAuditRecord() throws Exception {
        UUID org = UUID.randomUUID();
        UUID user = UUID.randomUUID();
        UUID device = UUID.randomUUID();
        UUID branch = UUID.randomUUID();
        UUID member = UUID.randomUUID();
        when(jdbc.queryForObject(anyString(), eq(Boolean.class), any(Object[].class))).thenReturn(true, true);
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);

        var payload = new ObjectMapper().createObjectNode()
            .put("memberId", member.toString())
            .put("kycStatus", "PENDING");
        SyncEventRequest event = new SyncEventRequest(
            UUID.randomUUID(), device, org, branch, "MEMBER_KYC",
            member, "MEMBER_KYC_PROFILE_SAVED", 1, Instant.now(), payload
        );

        SyncBatchResponse response = service.ingest(jwt(org, user, device, branch),
            new SyncBatchRequest(List.of(event)));

        assertEquals("ACCEPTED", response.results().get(0).status());
        verify(jdbc, times(2)).update(anyString(), any(Object[].class));
    }

    @Test
    void appliesLoanRepaymentWithInstallmentAllocationAndThreeLineJournal() throws Exception {
        UUID org = UUID.randomUUID();
        UUID user = UUID.randomUUID();
        UUID device = UUID.randomUUID();
        UUID branch = UUID.randomUUID();
        UUID member = UUID.randomUUID();
        UUID loanId = UUID.randomUUID();
        UUID repaymentId = UUID.randomUUID();
        UUID installmentId = UUID.randomUUID();
        when(jdbc.queryForObject(anyString(), eq(Boolean.class), any(Object[].class)))
            .thenReturn(true, true, true);
        when(jdbc.queryForObject(anyString(), eq(UUID.class), any(Object[].class)))
            .thenReturn(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);
        when(jdbc.queryForMap(anyString(), any(Object[].class))).thenReturn(
            java.util.Map.of("member_id", member, "branch_id", branch, "outstanding_paisa", 11000L,
                "principal_outstanding_paisa", 10000L, "interest_outstanding_paisa", 1000L, "status", "DISBURSED"),
            java.util.Map.of("installment_number", 1, "due_at", java.sql.Timestamp.from(Instant.parse("2026-02-01T00:00:00Z")),
                "due_amount_paisa", 5500L, "principal_due_paisa", 5000L, "interest_due_paisa", 500L,
                "principal_paid_paisa", 0L, "interest_paid_paisa", 0L, "status", "DUE"));
        var allocations = new ObjectMapper().createArrayNode();
        allocations.addObject().put("installmentId", installmentId.toString())
            .put("installmentNumber", 1).put("principalPoisha", 5000L).put("interestPoisha", 500L);
        var payload = new ObjectMapper().createObjectNode()
            .put("repaymentId", repaymentId.toString())
            .put("loanId", loanId.toString())
            .put("receiptNumber", "RCPT-001")
            .put("amountPoisha", 5500L)
            .put("idempotencyKey", "REPAY-001")
            .put("allowAdvancePayment", false)
            .set("allocations", allocations);
        SyncEventRequest event = new SyncEventRequest(
            UUID.randomUUID(), device, org, branch, "LOAN_REPAYMENT", repaymentId,
            "REPAYMENT_POSTED", 1, Instant.parse("2026-02-02T10:00:00Z"), payload
        );

        SyncBatchResponse response = service.ingest(jwt(org, user, device, branch),
            new SyncBatchRequest(List.of(event)));

        assertEquals("APPLIED", response.results().get(0).status());
        verify(jdbc, atLeast(13)).update(anyString(), any(Object[].class));
    }

    @Test
    void appliesLoanDisbursementOnlyWithBalancedInstallmentSchedule() throws Exception {
        UUID org = UUID.randomUUID();
        UUID user = UUID.randomUUID();
        UUID device = UUID.randomUUID();
        UUID branch = UUID.randomUUID();
        UUID member = UUID.randomUUID();
        UUID product = UUID.randomUUID();
        UUID applicationId = UUID.randomUUID();
        UUID loanId = UUID.randomUUID();
        when(jdbc.queryForObject(anyString(), eq(Boolean.class), any(Object[].class)))
            .thenReturn(true, true, false, true);
        when(jdbc.queryForObject(anyString(), eq(UUID.class), any(Object[].class)))
            .thenReturn(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        when(jdbc.queryForObject(anyString(), eq(Long.class), any(Object[].class))).thenReturn(1000000L);
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);
        when(jdbc.queryForMap(anyString(), any(Object[].class))).thenReturn(
            java.util.Map.of("member_id", member, "product_id", product, "branch_id", branch,
                "approved_principal_paisa", 10000L, "status", "APPROVED"));
        var schedule = new ObjectMapper().createArrayNode();
        schedule.addObject().put("id", UUID.randomUUID().toString()).put("installmentNumber", 1)
            .put("dueAtEpochMs", 1769904000000L).put("dueAmountPoisha", 5500L)
            .put("principalDuePoisha", 5000L).put("interestDuePoisha", 500L);
        schedule.addObject().put("id", UUID.randomUUID().toString()).put("installmentNumber", 2)
            .put("dueAtEpochMs", 1770508800000L).put("dueAmountPoisha", 5500L)
            .put("principalDuePoisha", 5000L).put("interestDuePoisha", 500L);
        var payload = new ObjectMapper().createObjectNode()
            .put("loanId", loanId.toString())
            .put("applicationId", applicationId.toString())
            .put("loanNumber", "LN-001")
            .put("principalPoisha", 10000L)
            .put("installmentAmountPoisha", 5500L)
            .put("totalInterestPoisha", 1000L)
            .put("totalDuePoisha", 11000L)
            .put("installmentCount", 2)
            .set("installments", schedule);
        SyncEventRequest event = new SyncEventRequest(
            UUID.randomUUID(), device, org, branch, "LOAN", loanId,
            "LOAN_DISBURSED", 1, Instant.parse("2026-02-01T10:00:00Z"), payload
        );

        SyncBatchResponse response = service.ingest(jwt(org, user, device, branch),
            new SyncBatchRequest(List.of(event)));

        assertEquals("APPLIED", response.results().get(0).status());
        verify(jdbc, atLeast(10)).update(anyString(), any(Object[].class));
    }

    @Test
    void rejectsSavingsWithdrawalThatBreachesMinimumBalance() throws Exception {
        UUID org = UUID.randomUUID();
        UUID user = UUID.randomUUID();
        UUID device = UUID.randomUUID();
        UUID branch = UUID.randomUUID();
        UUID member = UUID.randomUUID();
        UUID accountId = UUID.randomUUID();
        UUID transactionId = UUID.randomUUID();
        when(jdbc.queryForObject(anyString(), eq(Boolean.class), any(Object[].class))).thenReturn(true, true);
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);
        when(jdbc.queryForMap(anyString(), any(Object[].class))).thenReturn(
            java.util.Map.of("balance_paisa", 5000L, "branch_id", branch,
                "member_id", member, "minimum_balance_paisa", 1000L));
        var payload = new ObjectMapper().createObjectNode()
            .put("id", transactionId.toString())
            .put("accountId", accountId.toString())
            .put("memberId", member.toString())
            .put("transactionType", "WITHDRAWAL")
            .put("amountPoisha", 4500L)
            .put("idempotencyKey", "SAVINGS-WD-001");
        SyncEventRequest event = new SyncEventRequest(
            UUID.randomUUID(), device, org, branch, "SAVINGS_ACCOUNT", accountId,
            "SAVINGS_WITHDRAWAL", 1, Instant.now(), payload
        );

        SyncBatchResponse response = service.ingest(jwt(org, user, device, branch),
            new SyncBatchRequest(List.of(event)));

        assertEquals("CONFLICT", response.results().get(0).status());
        verify(jdbc, times(5)).update(anyString(), any(Object[].class));
    }

    @Test
    void appliesSavingsDepositWithBusinessIdempotencyAndBalancedJournal() throws Exception {
        UUID org = UUID.randomUUID();
        UUID user = UUID.randomUUID();
        UUID device = UUID.randomUUID();
        UUID branch = UUID.randomUUID();
        UUID member = UUID.randomUUID();
        UUID accountId = UUID.randomUUID();
        UUID transactionId = UUID.randomUUID();
        when(jdbc.queryForObject(anyString(), eq(Boolean.class), any(Object[].class)))
            .thenReturn(true, true, true);
        when(jdbc.queryForObject(anyString(), eq(UUID.class), any(Object[].class)))
            .thenReturn(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);
        when(jdbc.queryForMap(anyString(), any(Object[].class))).thenReturn(
            java.util.Map.of("balance_paisa", 5000L, "branch_id", branch,
                "member_id", member, "minimum_balance_paisa", 1000L));
        var payload = new ObjectMapper().createObjectNode()
            .put("id", transactionId.toString())
            .put("accountId", accountId.toString())
            .put("memberId", member.toString())
            .put("transactionType", "DEPOSIT")
            .put("amountPoisha", 2000L)
            .put("idempotencyKey", "SAVINGS-DEP-001");
        SyncEventRequest event = new SyncEventRequest(
            UUID.randomUUID(), device, org, branch, "SAVINGS_ACCOUNT", accountId,
            "SAVINGS_DEPOSIT", 1, Instant.now(), payload
        );

        SyncBatchResponse response = service.ingest(jwt(org, user, device, branch),
            new SyncBatchRequest(List.of(event)));

        assertEquals("APPLIED", response.results().get(0).status());
        verify(jdbc, atLeast(8)).update(anyString(), any(Object[].class));
    }

    @Test
    void appliesMemberMasterDataOnlyAfterSchemaAndBranchValidation() throws Exception {
        UUID org = UUID.randomUUID();
        UUID user = UUID.randomUUID();
        UUID device = UUID.randomUUID();
        UUID branch = UUID.randomUUID();
        UUID member = UUID.randomUUID();
        when(jdbc.queryForObject(anyString(), eq(Boolean.class), any(Object[].class))).thenReturn(true, true);
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);
        var payload = new ObjectMapper().createObjectNode()
            .put("id", member.toString())
            .put("branchId", branch.toString())
            .put("memberNumber", "M-001")
            .put("nameBn", "Member One");
        SyncEventRequest event = new SyncEventRequest(
            UUID.randomUUID(), device, org, branch, "MEMBER", member,
            "MEMBER_CREATED", 1, Instant.now(), payload
        );

        SyncBatchResponse response = service.ingest(jwt(org, user, device, branch),
            new SyncBatchRequest(List.of(event)));

        assertEquals("APPLIED", response.results().get(0).status());
        verify(jdbc, times(4)).update(anyString(), any(Object[].class));
    }

    @Test
    void rejectsUnknownOrIncompleteEventContractBeforePersisting() throws Exception {
        UUID org = UUID.randomUUID();
        UUID user = UUID.randomUUID();
        UUID device = UUID.randomUUID();
        UUID branch = UUID.randomUUID();
        when(jdbc.queryForObject(anyString(), eq(Boolean.class), any(Object[].class))).thenReturn(true, false);
        SyncEventRequest event = new SyncEventRequest(
            UUID.randomUUID(), device, org, branch, "MEMBER",
            UUID.randomUUID(), "UNREGISTERED_EVENT", 1, Instant.now(),
            new ObjectMapper().readTree("{}")
        );

        SyncBatchResponse response = service.ingest(jwt(org, user, device, branch),
            new SyncBatchRequest(List.of(event)));

        assertEquals("REJECTED", response.results().get(0).status());
        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }

    @Test
    void rejectsEventOutsideTokenBranchScope() throws Exception {
        UUID org = UUID.randomUUID();
        UUID user = UUID.randomUUID();
        UUID device = UUID.randomUUID();
        UUID allowedBranch = UUID.randomUUID();
        UUID otherBranch = UUID.randomUUID();
        SyncEventRequest event = new SyncEventRequest(
            UUID.randomUUID(), device, org, otherBranch, "MEMBER",
            UUID.randomUUID(), "MEMBER_UPDATED", 1, Instant.now(),
            new ObjectMapper().readTree("{}")
        );

        assertThrows(ResponseStatusException.class,
            () -> service.ingest(jwt(org, user, device, allowedBranch), new SyncBatchRequest(List.of(event))));
        verifyNoInteractions(jdbc);
    }

    @Test
    void appliesBranchTransferInitiationAndDestinationReceiptInOrder() throws Exception {
        UUID org = UUID.randomUUID();
        UUID user = UUID.randomUUID();
        UUID device = UUID.randomUUID();
        UUID source = UUID.randomUUID();
        UUID destination = UUID.randomUUID();
        UUID transferId = UUID.randomUUID();
        when(jdbc.queryForObject(anyString(), eq(Boolean.class), any(Object[].class)))
            .thenReturn(true, true, true, true, true, true, true);
        when(jdbc.queryForObject(anyString(), eq(UUID.class), any(Object[].class)))
            .thenReturn(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        when(jdbc.queryForObject(anyString(), eq(Long.class), any(Object[].class))).thenReturn(1000000L);
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);
        when(jdbc.queryForMap(anyString(), any(Object[].class))).thenReturn(
            java.util.Map.of("source_branch_id", source, "destination_branch_id", destination, "amount_paisa", 15000L));

        SyncEventRequest initiated = new SyncEventRequest(
            UUID.randomUUID(), device, org, source, "BRANCH_CASH_TRANSFER", transferId,
            "CASH_TRANSFER_INITIATED", 1, Instant.parse("2026-02-01T10:00:00Z"),
            new ObjectMapper().readTree("{\"transferId\":\"" + transferId + "\",\"sourceBranchId\":\"" + source +
                "\",\"destinationBranchId\":\"" + destination + "\",\"amountPoisha\":15000}"));
        SyncEventRequest received = new SyncEventRequest(
            UUID.randomUUID(), device, org, destination, "BRANCH_CASH_TRANSFER", transferId,
            "CASH_TRANSFER_RECEIVED", 1, Instant.parse("2026-02-01T11:00:00Z"),
            new ObjectMapper().readTree("{\"transferId\":\"" + transferId + "\",\"destinationBranchId\":\"" +
                destination + "\",\"amountPoisha\":15000}"));
        Jwt token = Jwt.withTokenValue("test-token").header("alg", "none")
            .claim("organization_id", org.toString()).claim("user_id", user.toString())
            .claim("device_id", device.toString())
            .claim("branch_ids", List.of(source.toString(), destination.toString()))
            .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(600)).build();

        SyncBatchResponse response = service.ingest(token, new SyncBatchRequest(List.of(initiated, received)));

        assertEquals(List.of("APPLIED", "APPLIED"),
            response.results().stream().map(SyncBatchResponse.EventResult::status).toList());
        verify(jdbc, times(1)).queryForMap(anyString(), any(Object[].class));
    }

    @Test
    void postsBranchExpenseToBalancedLedgerAndStoresMovement() throws Exception {
        UUID org = UUID.randomUUID();
        UUID user = UUID.randomUUID();
        UUID device = UUID.randomUUID();
        UUID branch = UUID.randomUUID();
        UUID movementId = UUID.randomUUID();
        when(jdbc.queryForObject(anyString(), eq(Boolean.class), any(Object[].class)))
            .thenReturn(true, true, true);
        when(jdbc.queryForObject(anyString(), eq(UUID.class), any(Object[].class)))
            .thenReturn(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        when(jdbc.queryForObject(anyString(), eq(Long.class), any(Object[].class))).thenReturn(50000L);
        when(jdbc.queryForObject(anyString(), eq(String.class), any(Object[].class))).thenReturn("EXPENSE");
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);
        var payload = new ObjectMapper().createObjectNode()
            .put("branchId", branch.toString())
            .put("movementType", "EXPENSE")
            .put("amountPoisha", 2500L)
            .put("description", "Office rent")
            .put("idempotencyKey", "EXP-001");
        SyncEventRequest event = new SyncEventRequest(
            UUID.randomUUID(), device, org, branch, "BRANCH_CASH_MOVEMENT", movementId,
            "CASH_MOVEMENT_POSTED", 1, Instant.parse("2026-02-01T10:00:00Z"), payload
        );

        SyncBatchResponse response = service.ingest(jwt(org, user, device, branch),
            new SyncBatchRequest(List.of(event)));

        assertEquals("APPLIED", response.results().get(0).status());
        verify(jdbc).update(contains("INSERT INTO server_cash_movements"), any(Object[].class));
        verify(jdbc).update(contains("INSERT INTO server_journal_lines"), any(Object[].class));
    }

    @Test
    void acceptsDailyCashCloseOnlyWhenItMatchesServerLedger() throws Exception {
        UUID org = UUID.randomUUID();
        UUID user = UUID.randomUUID();
        UUID device = UUID.randomUUID();
        UUID branch = UUID.randomUUID();
        UUID closeId = UUID.randomUUID();
        when(jdbc.queryForObject(anyString(), eq(Boolean.class), any(Object[].class)))
            .thenReturn(true, true);
        when(jdbc.queryForObject(anyString(), eq(UUID.class), any(Object[].class)))
            .thenReturn(UUID.randomUUID());
        when(jdbc.queryForObject(anyString(), eq(Long.class), any(Object[].class)))
            .thenReturn(10000L, 12000L);
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);
        var payload = new ObjectMapper().createObjectNode()
            .put("branchId", branch.toString())
            .put("businessDate", "2026-02-01")
            .put("openingCashPoisha", 10000L)
            .put("loanCollectionsPoisha", 2000L)
            .put("savingsDepositsPoisha", 0L)
            .put("savingsWithdrawalsPoisha", 0L)
            .put("expensesPoisha", 0L)
            .put("bankDepositsPoisha", 0L)
            .put("bankWithdrawalsPoisha", 0L)
            .put("transferInsPoisha", 0L)
            .put("transferOutsPoisha", 0L)
            .put("loanDisbursementsPoisha", 0L)
            .put("expectedClosingPoisha", 12000L)
            .put("countedClosingPoisha", 12000L)
            .put("variancePoisha", 0L);
        SyncEventRequest event = new SyncEventRequest(
            UUID.randomUUID(), device, org, branch, "BRANCH_CASH_DAY_CLOSING", closeId,
            "CASH_DAY_CLOSED", 1, Instant.parse("2026-02-01T18:00:00Z"), payload
        );

        SyncBatchResponse response = service.ingest(jwt(org, user, device, branch),
            new SyncBatchRequest(List.of(event)));

        assertEquals("APPLIED", response.results().get(0).status());
        verify(jdbc).update(contains("INSERT INTO server_cash_day_closings"), any(Object[].class));
    }

    @Test
    void canonicalHashIgnoresNestedJsonObjectKeyOrder() throws Exception {
        UUID org = UUID.randomUUID();
        UUID user = UUID.randomUUID();
        UUID device = UUID.randomUUID();
        UUID branch = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        UUID aggregateId = UUID.randomUUID();
        SyncEventRequest first = new SyncEventRequest(eventId, device, org, branch, "MEMBER",
            aggregateId, "MEMBER_UPDATED", 1, Instant.parse("2026-01-01T00:00:00Z"),
            new ObjectMapper().readTree("{\"outer\":{\"a\":1,\"b\":2},\"list\":[{\"x\":true,\"y\":false}]}"));
        SyncEventRequest reordered = new SyncEventRequest(eventId, device, org, branch, "MEMBER",
            aggregateId, "MEMBER_UPDATED", 1, Instant.parse("2026-01-01T00:00:00Z"),
            new ObjectMapper().readTree("{\"list\":[{\"y\":false,\"x\":true}],\"outer\":{\"b\":2,\"a\":1}}"));

        assertArrayEquals(service.payloadHash(first), service.payloadHash(reordered));
    }

    @Test
    void rejectsChangeDownloadForBranchOutsideTokenScope() {
        UUID org = UUID.randomUUID();
        UUID user = UUID.randomUUID();
        UUID device = UUID.randomUUID();
        UUID allowed = UUID.randomUUID();
        UUID denied = UUID.randomUUID();
        assertThrows(ResponseStatusException.class,
            () -> service.changes(jwt(org, user, device, allowed), denied, 0, 100));
        verifyNoInteractions(jdbc);
    }

    private Jwt jwt(UUID org, UUID user, UUID device, UUID branch) {
        return Jwt.withTokenValue("test-token")
            .header("alg", "none")
            .claim("organization_id", org.toString())
            .claim("user_id", user.toString())
            .claim("device_id", device.toString())
            .claim("branch_ids", List.of(branch.toString()))
            .issuedAt(Instant.now())
            .expiresAt(Instant.now().plusSeconds(600))
            .build();
    }
}
