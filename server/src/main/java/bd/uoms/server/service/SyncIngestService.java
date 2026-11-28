package bd.uoms.server.service;

import bd.uoms.server.api.SyncBatchRequest;
import bd.uoms.server.api.SyncBatchResponse;
import bd.uoms.server.api.SyncEventRequest;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;

@Service
public class SyncIngestService {
    private final JdbcTemplate jdbc;
    private final ObjectMapper canonicalMapper;

    public SyncIngestService(JdbcTemplate jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.canonicalMapper = mapper.copy().configure(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY, true)
            .configure(com.fasterxml.jackson.databind.SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);
    }

    @Transactional
    public SyncBatchResponse ingest(Jwt jwt, SyncBatchRequest batch) {
        UUID claimOrg = claimUuid(jwt, "organization_id");
        UUID claimUser = claimUuid(jwt, "user_id");
        UUID claimDevice = claimUuid(jwt, "device_id");
        Set<String> branchClaims = new HashSet<>(jwt.getClaimAsStringList("branch_ids") == null
            ? List.of() : jwt.getClaimAsStringList("branch_ids"));
        List<SyncBatchResponse.EventResult> results = new ArrayList<>();

        for (SyncEventRequest event : batch.events()) {
            if (!claimOrg.equals(event.organizationId()) || !claimDevice.equals(event.deviceId())
                || !branchClaims.contains(event.branchId().toString())) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Event organization, device or branch is outside token scope");
            }
            Boolean membershipValid = jdbc.queryForObject("""
                SELECT EXISTS (
                  SELECT 1
                  FROM registered_devices d
                  JOIN app_users u ON u.organization_id=d.organization_id AND u.id=d.user_id
                  JOIN user_branch_roles r
                    ON r.organization_id=d.organization_id AND r.user_id=d.user_id
                  JOIN branches b ON b.organization_id=r.organization_id AND b.id=r.branch_id
                  WHERE d.id=? AND d.organization_id=? AND d.user_id=? AND d.status='ACTIVE'
                    AND u.status='ACTIVE' AND b.status='ACTIVE'
                    AND r.organization_id=? AND r.user_id=? AND r.branch_id=?
                )
                """, Boolean.class, claimDevice, claimOrg, claimUser, claimOrg, claimUser, event.branchId());
            if (!Boolean.TRUE.equals(membershipValid)) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Device is not active or user lacks branch membership");
            }
            Boolean schemaValid = jdbc.queryForObject("""
                SELECT EXISTS (
                  SELECT 1 FROM sync_event_schemas
                  WHERE event_type=? AND aggregate_type=? AND schema_version=? AND enabled=TRUE
                    AND jsonb_exists_all(?::jsonb, required_payload_fields)
                )
                """, Boolean.class, event.eventType(), event.aggregateType(), event.schemaVersion(),
                writeJson(event.payload()));
            if (!Boolean.TRUE.equals(schemaValid)) {
                results.add(new SyncBatchResponse.EventResult(event.eventId(), "REJECTED",
                    "Unknown, disabled or incomplete event schema"));
                continue;
            }
            byte[] hash = payloadHash(event);
            int inserted = jdbc.update("""
                INSERT INTO sync_events
                  (organization_id,event_id,device_id,branch_id,aggregate_type,aggregate_id,
                   event_type,schema_version,payload,payload_sha256,client_occurred_at)
                VALUES (?,?,?,?,?,?,?, ?,?::jsonb,?,?)
                ON CONFLICT (organization_id,event_id) DO NOTHING
                """,
                event.organizationId(), event.eventId(), event.deviceId(), event.branchId(),
                event.aggregateType(), event.aggregateId(), event.eventType(), event.schemaVersion(),
                writeJson(event.payload()), hash, Timestamp.from(event.occurredAt()));

            if (inserted == 0) {
                byte[] existing = jdbc.queryForObject(
                    "SELECT payload_sha256 FROM sync_events WHERE organization_id=? AND event_id=?",
                    (rs, row) -> rs.getBytes(1), event.organizationId(), event.eventId());
                if (MessageDigest.isEqual(existing, hash)) {
                    String processingStatus = jdbc.queryForObject(
                        "SELECT processing_status FROM sync_events WHERE organization_id=? AND event_id=?",
                        String.class, event.organizationId(), event.eventId());
                    String acknowledgement = "APPLIED".equals(processingStatus) ? "APPLIED"
                        : "CONFLICT".equals(processingStatus) ? "CONFLICT"
                        : "REJECTED".equals(processingStatus) ? "REJECTED" : "DUPLICATE";
                    results.add(new SyncBatchResponse.EventResult(event.eventId(), acknowledgement,
                        "Previously received; current server status: " + processingStatus));
                } else {
                    jdbc.update("""
                        INSERT INTO sync_conflicts
                          (organization_id,event_id,branch_id,conflict_code,client_payload_hash)
                        VALUES (?,?,?,'IDEMPOTENCY_KEY_PAYLOAD_MISMATCH',?)
                        ON CONFLICT (organization_id,event_id,conflict_code) WHERE status='OPEN' DO NOTHING
                        """, event.organizationId(), event.eventId(), event.branchId(), hash);
                    jdbc.update("""
                        INSERT INTO server_audit_logs
                          (organization_id,branch_id,actor_user_id,device_id,action,resource_type,resource_id,correlation_id,details)
                        VALUES (?,?,?,?,'SYNC_EVENT_CONFLICT','SYNC_EVENT',?,?,?::jsonb)
                        """, event.organizationId(), event.branchId(), claimUser, event.deviceId(),
                        event.eventId(), event.eventId(), writeJson(Map.of("conflictCode", "IDEMPOTENCY_KEY_PAYLOAD_MISMATCH")));
                    results.add(new SyncBatchResponse.EventResult(event.eventId(), "CONFLICT", "Event ID reused with different content"));
                }
                continue;
            }

            jdbc.update("""
                INSERT INTO server_audit_logs
                  (organization_id,branch_id,actor_user_id,device_id,action,resource_type,resource_id,correlation_id,details)
                VALUES (?,?,?,?,'SYNC_EVENT_ACCEPTED','SYNC_EVENT',?,?,?::jsonb)
                """, event.organizationId(), event.branchId(), claimUser, event.deviceId(),
                event.eventId(), event.eventId(), writeJson(Map.of("eventType", event.eventType())));
            SyncBatchResponse.EventResult domainResult = applyBranchTransfer(event, claimUser);
            if (domainResult == null) domainResult = applyMasterDataEvent(event, claimUser);
            if (domainResult == null) domainResult = applyFinancialEvent(event, claimUser);
            if (domainResult != null) {
                results.add(domainResult);
            } else {
                results.add(new SyncBatchResponse.EventResult(event.eventId(), "ACCEPTED", "Stored; domain application is pending"));
            }
        }
        return new SyncBatchResponse(results);
    }

    private SyncBatchResponse.EventResult applyLoanRepayment(SyncEventRequest event, UUID actorUserId) {
        var p = event.payload();
        UUID repaymentId;
        UUID loanId;
        String receiptNumber;
        String idempotencyKey;
        long amount;
        boolean allowAdvance;
        try {
            repaymentId = UUID.fromString(p.path("repaymentId").asText());
            loanId = UUID.fromString(p.path("loanId").asText());
            receiptNumber = p.path("receiptNumber").asText("");
            idempotencyKey = p.path("idempotencyKey").asText("");
            amount = p.path("amountPoisha").asLong(-1);
            allowAdvance = p.path("allowAdvancePayment").asBoolean(false);
            if (!repaymentId.equals(event.aggregateId()) || receiptNumber.isBlank()
                || idempotencyKey.isBlank() || amount <= 0 || !p.path("allocations").isArray()
                || p.path("allocations").isEmpty()) throw new IllegalArgumentException();
        } catch (Exception ex) {
            return recordDomainConflict(event, actorUserId, "INVALID_LOAN_REPAYMENT", "Repayment payload or allocations are invalid");
        }

        Map<String, Object> loan;
        try {
            loan = jdbc.queryForMap("""
                SELECT member_id,branch_id,outstanding_paisa,principal_outstanding_paisa,
                       interest_outstanding_paisa,status
                FROM server_loans WHERE organization_id=? AND id=? FOR UPDATE
                """, event.organizationId(), loanId);
        } catch (Exception ex) {
            return recordDomainConflict(event, actorUserId, "LOAN_NOT_FOUND", "Loan has not been disbursed on the server");
        }
        UUID memberId = (UUID) loan.get("member_id");
        UUID branchId = (UUID) loan.get("branch_id");
        long outstanding = ((Number) loan.get("outstanding_paisa")).longValue();
        long principalOutstanding = ((Number) loan.get("principal_outstanding_paisa")).longValue();
        long interestOutstanding = ((Number) loan.get("interest_outstanding_paisa")).longValue();
        if (!"DISBURSED".equals(loan.get("status")) || !branchId.equals(event.branchId()) || outstanding < amount) {
            return recordDomainConflict(event, actorUserId, "LOAN_REPAYMENT_SCOPE_OR_BALANCE", "Loan is closed, outside this branch or has insufficient outstanding balance");
        }

        record Allocation(UUID installmentId, int installmentNumber, long principal, long interest,
                          long previousPrincipalPaid, long previousInterestPaid,
                          long principalDue, long interestDue, java.time.Instant dueAt) {}
        List<Allocation> allocations = new ArrayList<>();
        Set<UUID> installmentIds = new HashSet<>();
        long principalTotal = 0;
        long interestTotal = 0;
        try {
            var items = p.path("allocations");
            for (int index = 0; index < items.size(); index++) {
                var item = items.get(index);
                UUID installmentId = UUID.fromString(item.path("installmentId").asText());
                int installmentNumber = item.path("installmentNumber").asInt(-1);
                long principal = item.path("principalPoisha").asLong(-1);
                long interest = item.path("interestPoisha").asLong(-1);
                if (!installmentIds.add(installmentId) || installmentNumber <= 0
                    || principal < 0 || interest < 0 || Math.addExact(principal, interest) <= 0) {
                    throw new IllegalArgumentException();
                }
                Map<String, Object> installment = jdbc.queryForMap("""
                    SELECT installment_number,due_at,due_amount_paisa,principal_due_paisa,interest_due_paisa,
                           principal_paid_paisa,interest_paid_paisa,status
                    FROM server_loan_installments
                    WHERE organization_id=? AND loan_id=? AND id=? FOR UPDATE
                    """, event.organizationId(), loanId, installmentId);
                if (((Number) installment.get("installment_number")).intValue() != installmentNumber
                    || "PAID".equals(installment.get("status"))) throw new IllegalArgumentException();
                java.time.Instant dueAt = ((Timestamp) installment.get("due_at")).toInstant();
                if (!allowAdvance && dueAt.isAfter(event.occurredAt())) throw new IllegalArgumentException();
                long previousPrincipal = ((Number) installment.get("principal_paid_paisa")).longValue();
                long previousInterest = ((Number) installment.get("interest_paid_paisa")).longValue();
                long principalDue = ((Number) installment.get("principal_due_paisa")).longValue();
                long interestDue = ((Number) installment.get("interest_due_paisa")).longValue();
                if (principal > principalDue - previousPrincipal || interest > interestDue - previousInterest) {
                    throw new IllegalArgumentException();
                }
                principalTotal = Math.addExact(principalTotal, principal);
                interestTotal = Math.addExact(interestTotal, interest);
                allocations.add(new Allocation(installmentId, installmentNumber, principal, interest,
                    previousPrincipal, previousInterest, principalDue, interestDue, dueAt));
            }
        } catch (Exception ex) {
            return recordDomainConflict(event, actorUserId, "INVALID_REPAYMENT_ALLOCATION",
                "Repayment allocation references an invalid, future or overpaid installment");
        }
        if (Math.addExact(principalTotal, interestTotal) != amount
            || principalTotal > principalOutstanding || interestTotal > interestOutstanding) {
            return recordDomainConflict(event, actorUserId, "REPAYMENT_ALLOCATION_TOTAL_MISMATCH",
                "Principal and interest allocations do not match the receipt or loan outstanding components");
        }
        long outstandingAfter = outstanding - amount;
        int inserted = jdbc.update("""
            INSERT INTO server_loan_repayments
              (organization_id,id,branch_id,loan_id,member_id,event_id,receipt_number,amount_paisa,
               outstanding_after_paisa,idempotency_key,occurred_at)
            VALUES (?,?,?,?,?,?,?,?,?,?,?)
            ON CONFLICT DO NOTHING
            """, event.organizationId(), repaymentId, branchId, loanId, memberId, event.eventId(),
            receiptNumber, amount, outstandingAfter, idempotencyKey, Timestamp.from(event.occurredAt()));
        if (inserted != 1) {
            return recordDomainConflict(event, actorUserId, "REPAYMENT_IDEMPOTENCY_CONFLICT",
                "Repayment ID, receipt number or business idempotency key already exists");
        }

        int loanUpdated = jdbc.update("""
            UPDATE server_loans
            SET outstanding_paisa=?,principal_outstanding_paisa=?,interest_outstanding_paisa=?,
                status=CASE WHEN ?=0 THEN 'CLOSED' ELSE 'DISBURSED' END
            WHERE organization_id=? AND id=? AND outstanding_paisa=?
              AND principal_outstanding_paisa=? AND interest_outstanding_paisa=?
            """, outstandingAfter, principalOutstanding - principalTotal, interestOutstanding - interestTotal,
            outstandingAfter, event.organizationId(), loanId, outstanding, principalOutstanding, interestOutstanding);
        if (loanUpdated != 1) {
            throw new IllegalStateException("Loan balance changed while locked");
        }
        for (Allocation allocation : allocations) {
            long principalPaid = allocation.previousPrincipalPaid() + allocation.principal();
            long interestPaid = allocation.previousInterestPaid() + allocation.interest();
            String status = principalPaid == allocation.principalDue() && interestPaid == allocation.interestDue()
                ? "PAID" : "PARTIAL";
            jdbc.update("""
                UPDATE server_loan_installments
                SET principal_paid_paisa=?,interest_paid_paisa=?,status=?
                WHERE organization_id=? AND loan_id=? AND id=?
                  AND principal_paid_paisa=? AND interest_paid_paisa=?
                """, principalPaid, interestPaid, status, event.organizationId(), loanId,
                allocation.installmentId(), allocation.previousPrincipalPaid(), allocation.previousInterestPaid());
            jdbc.update("""
                INSERT INTO server_loan_repayment_allocations
                  (organization_id,repayment_id,loan_id,installment_id,installment_number,principal_paisa,interest_paisa)
                VALUES (?,?,?,?,?,?,?)
                """, event.organizationId(), repaymentId, loanId, allocation.installmentId(),
                allocation.installmentNumber(), allocation.principal(), allocation.interest());
        }
        postLoanRepaymentJournal(event, branchId, amount, principalTotal, interestTotal);
        jdbc.update("UPDATE sync_events SET processing_status='APPLIED' WHERE organization_id=? AND event_id=?",
            event.organizationId(), event.eventId());
        return new SyncBatchResponse.EventResult(event.eventId(), "APPLIED", "Loan repayment allocations and balanced journal posted");
    }

    private void postLoanRepaymentJournal(
        SyncEventRequest event, UUID branchId, long amount, long principal, long interest
    ) {
        if (amount != principal + interest) throw new IllegalArgumentException("Repayment journal is unbalanced");
        UUID cash = ensureSystemAccount(event.organizationId(), branchId, "CASH_ON_HAND");
        UUID loanPrincipal = principal > 0
            ? ensureSystemAccount(event.organizationId(), branchId, "LOAN_PRINCIPAL_RECEIVABLE") : null;
        UUID interestIncome = interest > 0
            ? ensureSystemAccount(event.organizationId(), branchId, "LOAN_INTEREST_INCOME") : null;
        UUID journalId = jdbc.queryForObject("""
            INSERT INTO server_journal_entries
              (organization_id,branch_id,event_id,journal_type,narration,occurred_at)
            VALUES (?,?,?,'LOAN_REPAYMENT',?,?) RETURNING id
            """, UUID.class, event.organizationId(), branchId, event.eventId(),
            event.payload().path("receiptNumber").asText("Loan repayment"), Timestamp.from(event.occurredAt()));
        jdbc.update("""
            INSERT INTO server_journal_lines
              (organization_id,journal_entry_id,account_id,debit_paisa,credit_paisa)
            VALUES (?,?,?, ?,0)
            """, event.organizationId(), journalId, cash, amount);
        if (principal > 0) {
            jdbc.update("""
                INSERT INTO server_journal_lines
                  (organization_id,journal_entry_id,account_id,debit_paisa,credit_paisa)
                VALUES (?,?,?,0,?)
                """, event.organizationId(), journalId, loanPrincipal, principal);
        }
        if (interest > 0) {
            jdbc.update("""
                INSERT INTO server_journal_lines
                  (organization_id,journal_entry_id,account_id,debit_paisa,credit_paisa)
                VALUES (?,?,?,0,?)
                """, event.organizationId(), journalId, interestIncome, interest);
        }
        Boolean balanced = jdbc.queryForObject("""
            SELECT COALESCE(SUM(debit_paisa),0)=COALESCE(SUM(credit_paisa),0)
            FROM server_journal_lines WHERE organization_id=? AND journal_entry_id=?
            """, Boolean.class, event.organizationId(), journalId);
        if (!Boolean.TRUE.equals(balanced)) throw new IllegalStateException("Loan repayment journal is not balanced");
        Map<UUID, long[]> movements = new HashMap<>();
        movements.put(cash, new long[]{amount, 0});
        if (principal > 0) movements.put(loanPrincipal, new long[]{0, principal});
        if (interest > 0) movements.put(interestIncome, new long[]{0, interest});
        applyAccountMovements(event.organizationId(), movements);
    }

    private SyncBatchResponse.EventResult applyLoanDisbursement(SyncEventRequest event, UUID actorUserId) {
        var p = event.payload();
        UUID loanId;
        UUID applicationId;
        long principal;
        long totalInterest;
        long totalDue;
        long installmentAmount;
        String loanNumber;
        try {
            loanId = UUID.fromString(p.path("loanId").asText());
            applicationId = UUID.fromString(p.path("applicationId").asText());
            principal = p.path("principalPoisha").asLong(-1);
            totalInterest = p.path("totalInterestPoisha").asLong(-1);
            totalDue = p.path("totalDuePoisha").asLong(-1);
            installmentAmount = p.path("installmentAmountPoisha").asLong(-1);
            loanNumber = p.path("loanNumber").asText("");
            if (!loanId.equals(event.aggregateId()) || principal <= 0 || totalInterest < 0
                || totalDue != Math.addExact(principal, totalInterest) || installmentAmount <= 0
                || loanNumber.isBlank() || !p.path("installments").isArray()) throw new IllegalArgumentException();
        } catch (Exception ex) {
            return recordDomainConflict(event, actorUserId, "INVALID_LOAN_DISBURSEMENT", "Loan disbursement payload or schedule totals are invalid");
        }

        Map<String, Object> application;
        try {
            application = jdbc.queryForMap("""
                SELECT member_id,product_id,branch_id,approved_principal_paisa,status
                FROM server_loan_applications
                WHERE organization_id=? AND id=? FOR UPDATE
                """, event.organizationId(), applicationId);
        } catch (Exception ex) {
            return recordDomainConflict(event, actorUserId, "LOAN_APPLICATION_NOT_FOUND", "Approved loan application has not synchronized");
        }
        UUID memberId = (UUID) application.get("member_id");
        UUID productId = (UUID) application.get("product_id");
        UUID branchId = (UUID) application.get("branch_id");
        Number approvedAmount = (Number) application.get("approved_principal_paisa");
        if (!"APPROVED".equals(application.get("status")) || approvedAmount == null
            || approvedAmount.longValue() != principal || !branchId.equals(event.branchId())) {
            return recordDomainConflict(event, actorUserId, "LOAN_APPROVAL_MISMATCH", "Disbursement must match an approved application and authorized branch");
        }

        var schedule = p.path("installments");
        int count = schedule.size();
        if (count < 1 || count != p.path("installmentCount").asInt(-1)) {
            return recordDomainConflict(event, actorUserId, "LOAN_SCHEDULE_COUNT", "Installment schedule count is inconsistent");
        }
        record ScheduleRow(UUID id, int number, java.time.Instant dueAt, long dueAmount, long principalDue, long interestDue) {}
        List<ScheduleRow> rows = new ArrayList<>();
        Set<UUID> ids = new HashSet<>();
        long principalSum = 0;
        long interestSum = 0;
        try {
            for (int index = 0; index < count; index++) {
                var item = schedule.get(index);
                UUID installmentId = UUID.fromString(item.path("id").asText());
                int number = item.path("installmentNumber").asInt(-1);
                long dueAmount = item.path("dueAmountPoisha").asLong(-1);
                long principalDue = item.path("principalDuePoisha").asLong(-1);
                long interestDue = item.path("interestDuePoisha").asLong(-1);
                long dueAt = item.path("dueAtEpochMs").asLong(-1);
                if (!ids.add(installmentId) || number != index + 1 || dueAmount <= 0
                    || principalDue < 0 || interestDue < 0 || dueAmount != Math.addExact(principalDue, interestDue)
                    || dueAt <= 0) throw new IllegalArgumentException();
                principalSum = Math.addExact(principalSum, principalDue);
                interestSum = Math.addExact(interestSum, interestDue);
                rows.add(new ScheduleRow(installmentId, number, java.time.Instant.ofEpochMilli(dueAt),
                    dueAmount, principalDue, interestDue));
            }
        } catch (Exception ex) {
            return recordDomainConflict(event, actorUserId, "INVALID_LOAN_SCHEDULE", "Installment schedule contains invalid IDs, dates or amounts");
        }
        if (principalSum != principal || interestSum != totalInterest
            || Math.addExact(principalSum, interestSum) != totalDue) {
            return recordDomainConflict(event, actorUserId, "LOAN_SCHEDULE_TOTAL_MISMATCH", "Installment components do not reconcile to principal and interest totals");
        }

        Boolean alreadyDisbursed = jdbc.queryForObject("""
            SELECT EXISTS (SELECT 1 FROM server_loans WHERE organization_id=? AND (id=? OR application_id=? OR loan_number=?))
            """, Boolean.class, event.organizationId(), loanId, applicationId, loanNumber);
        if (Boolean.TRUE.equals(alreadyDisbursed)) {
            return recordDomainConflict(event, actorUserId, "LOAN_ALREADY_DISBURSED", "Application or loan number has already been disbursed");
        }
        if (!hasSufficientBalance(event.organizationId(), branchId, "CASH_ON_HAND", principal)) {
            return recordDomainConflict(event, actorUserId, "INSUFFICIENT_BRANCH_CASH",
                "Branch cash balance is insufficient for this loan disbursement");
        }
        jdbc.update("""
            INSERT INTO server_loans
              (organization_id,id,branch_id,member_id,product_id,application_id,disbursement_event_id,
               loan_number,principal_paisa,installment_amount_paisa,total_interest_paisa,total_due_paisa,
               outstanding_paisa,principal_outstanding_paisa,interest_outstanding_paisa,disbursed_at)
            VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
            """, event.organizationId(), loanId, branchId, memberId, productId, applicationId,
            event.eventId(), loanNumber, principal, installmentAmount, totalInterest, totalDue,
            totalDue, principal, totalInterest, Timestamp.from(event.occurredAt()));
        for (ScheduleRow row : rows) {
            jdbc.update("""
                INSERT INTO server_loan_installments
                  (organization_id,id,branch_id,loan_id,installment_number,due_at,due_amount_paisa,
                   principal_due_paisa,interest_due_paisa)
                VALUES (?,?,?,?,?,?,?,?,?)
                """, event.organizationId(), row.id(), branchId, loanId, row.number(),
                Timestamp.from(row.dueAt()), row.dueAmount(), row.principalDue(), row.interestDue());
        }
        postBalancedJournal(event, branchId, "LOAN_DISBURSED",
            "LOAN_PRINCIPAL_RECEIVABLE", "CASH_ON_HAND", principal, true);
        jdbc.update("""
            UPDATE server_loan_applications SET status='DISBURSED'
            WHERE organization_id=? AND id=? AND status='APPROVED'
            """, event.organizationId(), applicationId);
        jdbc.update("UPDATE sync_events SET processing_status='APPLIED' WHERE organization_id=? AND event_id=?",
            event.organizationId(), event.eventId());
        return new SyncBatchResponse.EventResult(event.eventId(), "APPLIED", "Loan disbursement, installment schedule and balanced journal posted");
    }

    private SyncBatchResponse.EventResult applyCashMovement(SyncEventRequest event, UUID actorUserId) {
        var p = event.payload();
        String movementType = p.path("movementType").asText("");
        long amount = p.path("amountPoisha").asLong(-1);
        String idempotencyKey = p.path("idempotencyKey").asText("");
        String description = p.path("description").asText("");
        String counterparty = optionalText(p, "counterparty");
        String referenceNumber = optionalText(p, "referenceNumber");
        UUID payloadBranch;
        try {
            payloadBranch = UUID.fromString(p.path("branchId").asText());
            if (!payloadBranch.equals(event.branchId()) || amount <= 0 || idempotencyKey.isBlank()
                || description.isBlank() || !Set.of("EXPENSE", "BANK_DEPOSIT", "BANK_WITHDRAWAL").contains(movementType)
                || !"BRANCH_CASH_MOVEMENT".equals(event.aggregateType())) {
                throw new IllegalArgumentException();
            }
        } catch (Exception ex) {
            return recordDomainConflict(event, actorUserId, "INVALID_CASH_MOVEMENT",
                "Cash movement must contain a valid branch, supported type, positive amount, description and idempotency key");
        }

        String debitCode;
        String creditCode;
        String journalType;
        String balanceAccount;
        switch (movementType) {
            case "EXPENSE" -> {
                debitCode = "OPERATING_EXPENSE";
                creditCode = "CASH_ON_HAND";
                journalType = "EXPENSE_POSTED";
                balanceAccount = "CASH_ON_HAND";
            }
            case "BANK_DEPOSIT" -> {
                debitCode = "BANK_ACCOUNT";
                creditCode = "CASH_ON_HAND";
                journalType = "BANK_DEPOSIT";
                balanceAccount = "CASH_ON_HAND";
            }
            case "BANK_WITHDRAWAL" -> {
                debitCode = "CASH_ON_HAND";
                creditCode = "BANK_ACCOUNT";
                journalType = "BANK_WITHDRAWAL";
                balanceAccount = "BANK_ACCOUNT";
            }
            default -> throw new IllegalStateException("Unsupported cash movement");
        }
        if (!hasSufficientBalance(event.organizationId(), event.branchId(), balanceAccount, amount)) {
            return recordDomainConflict(event, actorUserId,
                "INSUFFICIENT_" + ("BANK_ACCOUNT".equals(balanceAccount) ? "BANK_BALANCE" : "BRANCH_CASH"),
                "The branch " + ("BANK_ACCOUNT".equals(balanceAccount) ? "bank" : "cash") + " balance is insufficient for this movement");
        }
        int inserted = jdbc.update("""
            INSERT INTO server_cash_movements
              (organization_id,id,branch_id,event_id,movement_type,amount_paisa,description,
               counterparty,reference_number,idempotency_key,occurred_at)
            VALUES (?,?,?,?,?,?,?,?,?,?,?)
            ON CONFLICT DO NOTHING
            """, event.organizationId(), event.aggregateId(), event.branchId(), event.eventId(),
            movementType, amount, description, counterparty, referenceNumber, idempotencyKey,
            Timestamp.from(event.occurredAt()));
        if (inserted != 1) {
            return recordDomainConflict(event, actorUserId, "CASH_MOVEMENT_IDEMPOTENCY_CONFLICT",
                "Cash movement ID or business idempotency key already exists");
        }
        postBalancedJournal(event, event.branchId(), journalType, debitCode, creditCode, amount, true);
        jdbc.update("UPDATE sync_events SET processing_status='APPLIED' WHERE organization_id=? AND event_id=?",
            event.organizationId(), event.eventId());
        return new SyncBatchResponse.EventResult(event.eventId(), "APPLIED",
            "Cash movement and balanced journal posted");
    }

    private SyncBatchResponse.EventResult applyCashDayClosing(SyncEventRequest event, UUID actorUserId) {
        var p = event.payload();
        try {
            UUID branchId = UUID.fromString(p.path("branchId").asText());
            java.time.LocalDate date = java.time.LocalDate.parse(p.path("businessDate").asText());
            if (!branchId.equals(event.branchId()) || !"BRANCH_CASH_DAY_CLOSING".equals(event.aggregateType())) {
                throw new IllegalArgumentException("Branch or aggregate mismatch");
            }
            long opening = requiredNonNegative(p, "openingCashPoisha");
            long counted = requiredNonNegative(p, "countedClosingPoisha");
            long expected = requiredNonNegative(p, "expectedClosingPoisha");
            long variance = p.path("variancePoisha").asLong(Long.MIN_VALUE);
            long[] components = new long[] {
                requiredNonNegative(p, "loanCollectionsPoisha"), requiredNonNegative(p, "savingsDepositsPoisha"),
                requiredNonNegative(p, "savingsWithdrawalsPoisha"), requiredNonNegative(p, "expensesPoisha"),
                requiredNonNegative(p, "bankDepositsPoisha"), requiredNonNegative(p, "bankWithdrawalsPoisha"),
                requiredNonNegative(p, "transferInsPoisha"), requiredNonNegative(p, "transferOutsPoisha"),
                requiredNonNegative(p, "loanDisbursementsPoisha")
            };
            long cashIn = Math.addExact(Math.addExact(components[0], components[1]),
                Math.addExact(components[5], components[6]));
            long cashOut = Math.addExact(Math.addExact(components[2], components[3]),
                Math.addExact(Math.addExact(components[4], components[7]), components[8]));
            if (Math.addExact(opening, Math.subtractExact(cashIn, cashOut)) != expected
                || Math.subtractExact(counted, expected) != variance) {
                return recordDomainConflict(event, actorUserId, "CASH_CLOSE_ARITHMETIC_MISMATCH",
                    "Cash closing totals or variance do not reconcile");
            }

            UUID cashAccount = ensureSystemAccount(event.organizationId(), branchId, "CASH_ON_HAND");
            java.time.ZoneOffset dhaka = java.time.ZoneOffset.ofHours(6);
            Timestamp start = Timestamp.from(date.atStartOfDay(dhaka).toInstant());
            Timestamp end = Timestamp.from(date.plusDays(1).atStartOfDay(dhaka).toInstant());
            Long serverOpening = jdbc.queryForObject("""
                SELECT COALESCE(SUM(l.debit_paisa-l.credit_paisa),0)
                FROM server_journal_lines l
                JOIN server_journal_entries j ON j.organization_id=l.organization_id AND j.id=l.journal_entry_id
                WHERE j.organization_id=? AND j.branch_id=? AND l.account_id=? AND j.occurred_at<?
                """, Long.class, event.organizationId(), branchId, cashAccount, start);
            Long serverExpected = jdbc.queryForObject("""
                SELECT COALESCE(SUM(l.debit_paisa-l.credit_paisa),0)
                FROM server_journal_lines l
                JOIN server_journal_entries j ON j.organization_id=l.organization_id AND j.id=l.journal_entry_id
                WHERE j.organization_id=? AND j.branch_id=? AND l.account_id=? AND j.occurred_at<?
                """, Long.class, event.organizationId(), branchId, cashAccount, end);
            if (serverOpening == null || serverExpected == null || opening != serverOpening || expected != serverExpected) {
                return recordDomainConflict(event, actorUserId, "CASH_CLOSE_LEDGER_MISMATCH",
                    "Submitted opening or expected closing cash does not match the server ledger");
            }
            int inserted = jdbc.update("""
                INSERT INTO server_cash_day_closings
                  (organization_id,id,branch_id,event_id,business_date,opening_cash_paisa,
                   expected_closing_paisa,counted_closing_paisa,variance_paisa,notes,occurred_at)
                VALUES (?,?,?,?,?,?,?,?,?,?,?) ON CONFLICT DO NOTHING
                """, event.organizationId(), event.aggregateId(), branchId, event.eventId(),
                java.sql.Date.valueOf(date), opening, expected, counted, variance,
                optionalText(p, "notes"), Timestamp.from(event.occurredAt()));
            if (inserted != 1) {
                return recordDomainConflict(event, actorUserId, "CASH_DAY_ALREADY_CLOSED",
                    "This branch business date already has a cash closing");
            }
            jdbc.update("UPDATE sync_events SET processing_status='APPLIED' WHERE organization_id=? AND event_id=?",
                event.organizationId(), event.eventId());
            return new SyncBatchResponse.EventResult(event.eventId(), "APPLIED",
                variance == 0 ? "Cash day closed and reconciled with server ledger"
                    : "Cash day closed with a recorded cash variance");
        } catch (ArithmeticException | java.time.DateTimeException | IllegalArgumentException ex) {
            return recordDomainConflict(event, actorUserId, "INVALID_CASH_DAY_CLOSING",
                "Cash closing contains invalid dates, identifiers or amounts");
        }
    }

    private long requiredNonNegative(com.fasterxml.jackson.databind.JsonNode payload, String field) {
        if (!payload.has(field) || !payload.get(field).canConvertToLong()) {
            throw new IllegalArgumentException("Missing or invalid " + field);
        }
        long value = payload.get(field).asLong();
        if (value < 0) throw new IllegalArgumentException("Negative " + field);
        return value;
    }

    private SyncBatchResponse.EventResult applyFinancialEvent(SyncEventRequest event, UUID actorUserId) {
        if ("LOAN_DISBURSED".equals(event.eventType())) return applyLoanDisbursement(event, actorUserId);
        if ("REPAYMENT_POSTED".equals(event.eventType())) return applyLoanRepayment(event, actorUserId);
        if ("CASH_MOVEMENT_POSTED".equals(event.eventType())) return applyCashMovement(event, actorUserId);
        if ("CASH_DAY_CLOSED".equals(event.eventType())) return applyCashDayClosing(event, actorUserId);
        if (!Set.of("SAVINGS_DEPOSIT", "SAVINGS_WITHDRAWAL").contains(event.eventType())) return null;
        var p = event.payload();
        UUID transactionId;
        UUID accountId;
        UUID memberId;
        long amount;
        String idempotencyKey;
        try {
            transactionId = UUID.fromString(p.path("id").asText());
            accountId = UUID.fromString(p.path("accountId").asText());
            memberId = UUID.fromString(p.path("memberId").asText());
            amount = p.path("amountPoisha").asLong(-1);
            idempotencyKey = p.path("idempotencyKey").asText("");
            if (amount <= 0 || idempotencyKey.isBlank() || !accountId.equals(event.aggregateId())) {
                throw new IllegalArgumentException();
            }
        } catch (Exception ex) {
            return recordDomainConflict(event, actorUserId, "INVALID_SAVINGS_TRANSACTION", "Savings transaction payload is invalid");
        }
        String type = "SAVINGS_DEPOSIT".equals(event.eventType()) ? "DEPOSIT" : "WITHDRAWAL";
        if (!type.equals(p.path("transactionType").asText())) {
            return recordDomainConflict(event, actorUserId, "SAVINGS_TYPE_MISMATCH", "Savings transaction type does not match event type");
        }

        Map<String, Object> account;
        try {
            account = jdbc.queryForMap("""
                SELECT a.balance_paisa,a.branch_id,a.member_id,p.minimum_balance_paisa
                FROM server_savings_accounts a
                JOIN server_savings_products p
                  ON p.organization_id=a.organization_id AND p.id=a.product_id
                WHERE a.organization_id=? AND a.id=? AND a.status='ACTIVE' AND p.status='ACTIVE'
                FOR UPDATE OF a
                """, event.organizationId(), accountId);
        } catch (Exception ex) {
            return recordDomainConflict(event, actorUserId, "SAVINGS_ACCOUNT_NOT_FOUND", "Savings account or product is not active on the server");
        }
        UUID accountBranch = (UUID) account.get("branch_id");
        UUID accountMember = (UUID) account.get("member_id");
        if (!event.branchId().equals(accountBranch) || !memberId.equals(accountMember)) {
            return recordDomainConflict(event, actorUserId, "SAVINGS_ACCOUNT_SCOPE_MISMATCH", "Savings account does not belong to the authorized branch/member");
        }
        long currentBalance = ((Number) account.get("balance_paisa")).longValue();
        long minimumBalance = ((Number) account.get("minimum_balance_paisa")).longValue();
        long nextBalance;
        try {
            nextBalance = "DEPOSIT".equals(type) ? Math.addExact(currentBalance, amount) : Math.subtractExact(currentBalance, amount);
        } catch (ArithmeticException ex) {
            return recordDomainConflict(event, actorUserId, "SAVINGS_BALANCE_OVERFLOW", "Savings balance arithmetic overflow");
        }
        if ("WITHDRAWAL".equals(type) && nextBalance < minimumBalance) {
            return recordDomainConflict(event, actorUserId, "SAVINGS_MINIMUM_BALANCE", "Withdrawal would breach the product minimum balance");
        }
        if ("WITHDRAWAL".equals(type)
            && (!hasSufficientBalance(event.organizationId(), event.branchId(), "CASH_ON_HAND", amount)
                || !hasSufficientBalance(event.organizationId(), event.branchId(), "SAVINGS_LIABILITY", amount))) {
            return recordDomainConflict(event, actorUserId, "INSUFFICIENT_CASH_OR_SAVINGS_LIABILITY",
                "Branch cash or recorded savings liability is insufficient for this withdrawal");
        }
        int inserted = jdbc.update("""
            INSERT INTO server_savings_transactions
              (organization_id,id,branch_id,account_id,member_id,event_id,transaction_type,
               amount_paisa,balance_after_paisa,idempotency_key,occurred_at)
            VALUES (?,?,?,?,?,?,?,?,?,?,?)
            ON CONFLICT DO NOTHING
            """, event.organizationId(), transactionId, event.branchId(), accountId, memberId,
            event.eventId(), type, amount, nextBalance, idempotencyKey, Timestamp.from(event.occurredAt()));
        if (inserted != 1) {
            return recordDomainConflict(event, actorUserId, "SAVINGS_IDEMPOTENCY_CONFLICT",
                "Savings transaction ID or business idempotency key already exists");
        }
        int updated = jdbc.update("""
            UPDATE server_savings_accounts SET balance_paisa=?
            WHERE organization_id=? AND id=? AND balance_paisa=?
            """, nextBalance, event.organizationId(), accountId, currentBalance);
        if (updated != 1) {
            return recordDomainConflict(event, actorUserId, "SAVINGS_BALANCE_CONFLICT", "Savings balance changed during posting");
        }
        if ("DEPOSIT".equals(type)) {
            postBalancedJournal(event, event.branchId(), "SAVINGS_DEPOSIT",
                "CASH_ON_HAND", "SAVINGS_LIABILITY", amount, true);
        } else {
            postBalancedJournal(event, event.branchId(), "SAVINGS_WITHDRAWAL",
                "SAVINGS_LIABILITY", "CASH_ON_HAND", amount, true);
        }
        jdbc.update("UPDATE sync_events SET processing_status='APPLIED' WHERE organization_id=? AND event_id=?",
            event.organizationId(), event.eventId());
        return new SyncBatchResponse.EventResult(event.eventId(), "APPLIED", "Savings transaction and balanced journal posted");
    }

    private SyncBatchResponse.EventResult applyMasterDataEvent(SyncEventRequest event, UUID actorUserId) {
        if (!Set.of(
            "MEMBER_CREATED", "CENTER_CREATED", "FIELD_OFFICER_CREATED", "MEMBER_GROUP_CREATED",
            "SAVINGS_PRODUCT_CREATED", "SAVINGS_ACCOUNT_OPENED", "LOAN_PRODUCT_CREATED",
            "LOAN_APPLICATION_SUBMITTED", "LOAN_APPLICATION_APPROVED", "LOAN_APPLICATION_REJECTED",
            "ACCOUNT_HEAD_CREATED"
        ).contains(event.eventType())) return null;
        var p = event.payload();
        UUID id;
        try {
            id = UUID.fromString(p.path("id").asText(event.aggregateId().toString()));
        } catch (Exception ex) {
            return recordDomainConflict(event, actorUserId, "INVALID_MASTER_DATA_ID", "Master-data ID is invalid");
        }
        if (!id.equals(event.aggregateId())) {
            return recordDomainConflict(event, actorUserId, "MASTER_DATA_ID_MISMATCH", "Payload ID does not match aggregate ID");
        }
        String branchText = p.path("branchId").asText("");
        if (!branchText.isBlank()) {
            try {
                if (!event.branchId().equals(UUID.fromString(branchText))) {
                    return recordDomainConflict(event, actorUserId, "MASTER_DATA_BRANCH_MISMATCH", "Payload branch does not match authorized event branch");
                }
            } catch (Exception ex) {
                return recordDomainConflict(event, actorUserId, "INVALID_MASTER_DATA_BRANCH", "Payload branch ID is invalid");
            }
        }
        int inserted;
        try {
        switch (event.eventType()) {
            case "MEMBER_CREATED" -> {
                inserted = jdbc.update("""
                    INSERT INTO server_members
                      (organization_id,id,branch_id,member_number,name_bn,name_en,phone,status)
                    VALUES (?,?,?,?,?,?,?,'ACTIVE')
                    ON CONFLICT DO NOTHING
                    """, event.organizationId(), id, event.branchId(), p.path("memberNumber").asText(),
                    p.path("nameBn").asText(), optionalText(p,"nameEn"), optionalText(p,"phone"));
            }
            case "CENTER_CREATED" -> {
                inserted = jdbc.update("""
                    INSERT INTO server_centers
                      (organization_id,id,branch_id,code,name_bn,name_en,meeting_day)
                    VALUES (?,?,?,?,?,?,?)
                    ON CONFLICT DO NOTHING
                    """, event.organizationId(), id, event.branchId(), p.path("code").asText(),
                    p.path("nameBn").asText(), optionalText(p,"nameEn"), optionalText(p,"meetingDay"));
            }
            case "FIELD_OFFICER_CREATED" -> {
                inserted = jdbc.update("""
                    INSERT INTO server_field_officers
                      (organization_id,id,branch_id,employee_code,name_bn,name_en,phone)
                    VALUES (?,?,?,?,?,?,?)
                    ON CONFLICT DO NOTHING
                    """, event.organizationId(), id, event.branchId(), p.path("employeeCode").asText(),
                    p.path("nameBn").asText(), optionalText(p,"nameEn"), optionalText(p,"phone"));
            }
            case "MEMBER_GROUP_CREATED" -> {
                UUID centerId = uuidField(p,"centerId");
                UUID officerId = optionalUuidField(p,"fieldOfficerId");
                inserted = jdbc.update("""
                    INSERT INTO server_member_groups
                      (organization_id,id,branch_id,center_id,field_officer_id,code,name_bn,name_en,meeting_day)
                    SELECT ?,?,?,?,?,?,?,?,?
                    WHERE EXISTS (SELECT 1 FROM server_centers WHERE organization_id=? AND id=? AND branch_id=?)
                    AND (?::uuid IS NULL OR EXISTS (SELECT 1 FROM server_field_officers WHERE organization_id=? AND id=? AND branch_id=?))
                    ON CONFLICT DO NOTHING
                    """, event.organizationId(), id, event.branchId(), centerId, officerId,
                    p.path("code").asText(), p.path("nameBn").asText(), optionalText(p,"nameEn"),
                    optionalText(p,"meetingDay"), event.organizationId(), centerId, event.branchId(),
                    officerId, event.organizationId(), officerId, event.branchId());
            }
            case "SAVINGS_PRODUCT_CREATED" -> {
                inserted = jdbc.update("""
                    INSERT INTO server_savings_products
                      (organization_id,id,code,name_bn,name_en,minimum_balance_paisa,annual_rate_basis_points)
                    VALUES (?,?,?,?,?,?,?)
                    ON CONFLICT DO NOTHING
                    """, event.organizationId(), id, p.path("code").asText(), p.path("nameBn").asText(),
                    optionalText(p,"nameEn"), p.path("minimumBalancePoisha").asLong(0),
                    p.path("annualRateBasisPoints").asInt(0));
            }
            case "SAVINGS_ACCOUNT_OPENED" -> {
                UUID memberId = uuidField(p,"memberId");
                UUID productId = uuidField(p,"productId");
                inserted = jdbc.update("""
                    INSERT INTO server_savings_accounts
                      (organization_id,id,branch_id,member_id,product_id,account_number)
                    SELECT ?,?,?,?,?,?
                    WHERE EXISTS (SELECT 1 FROM server_members WHERE organization_id=? AND id=? AND branch_id=?)
                    AND EXISTS (SELECT 1 FROM server_savings_products WHERE organization_id=? AND id=? AND status='ACTIVE')
                    ON CONFLICT DO NOTHING
                    """, event.organizationId(), id, event.branchId(), memberId, productId,
                    p.path("accountNumber").asText(), event.organizationId(), memberId, event.branchId(),
                    event.organizationId(), productId);
            }
            case "LOAN_PRODUCT_CREATED" -> {
                inserted = jdbc.update("""
                    INSERT INTO server_loan_products
                      (organization_id,id,code,name_bn,annual_rate_basis_points,term_months)
                    VALUES (?,?,?,?,?,?)
                    ON CONFLICT DO NOTHING
                    """, event.organizationId(), id, p.path("code").asText(), optionalText(p,"nameBn"),
                    p.path("annualRateBasisPoints").asInt(0), p.path("termMonths").asInt(1));
            }
            case "LOAN_APPLICATION_SUBMITTED" -> {
                UUID memberId = uuidField(p,"memberId");
                UUID productId = uuidField(p,"productId");
                long principal = p.path("requestedPrincipalPoisha").asLong(-1);
                if (principal <= 0) {
                    return recordDomainConflict(event, actorUserId, "INVALID_LOAN_PRINCIPAL", "Requested loan principal must be positive");
                }
                inserted = jdbc.update("""
                    INSERT INTO server_loan_applications
                      (organization_id,id,branch_id,member_id,product_id,application_number,
                       requested_principal_paisa,requested_term_months)
                    SELECT ?,?,?,?,?,?,?,p.term_months
                    FROM server_loan_products p
                    WHERE p.organization_id=? AND p.id=? AND p.status='ACTIVE'
                      AND EXISTS (SELECT 1 FROM server_members m WHERE m.organization_id=? AND m.id=? AND m.branch_id=?)
                    ON CONFLICT DO NOTHING
                    """, event.organizationId(), id, event.branchId(), memberId, productId,
                    p.path("applicationNumber").asText(), principal, event.organizationId(), productId,
                    event.organizationId(), memberId, event.branchId());
            }
            case "LOAN_APPLICATION_APPROVED" -> {
                long approved = p.path("approvedPrincipalPoisha").asLong(-1);
                if (approved <= 0) {
                    return recordDomainConflict(event, actorUserId, "INVALID_APPROVED_PRINCIPAL", "Approved principal must be positive");
                }
                inserted = jdbc.update("""
                    UPDATE server_loan_applications SET status='APPROVED',approved_principal_paisa=?
                    WHERE organization_id=? AND id=? AND status='SUBMITTED'
                    """, approved, event.organizationId(), uuidField(p,"applicationId"));
            }
            case "LOAN_APPLICATION_REJECTED" -> {
                inserted = jdbc.update("""
                    UPDATE server_loan_applications SET status='REJECTED'
                    WHERE organization_id=? AND id=? AND status='SUBMITTED'
                    """, event.organizationId(), uuidField(p,"applicationId"));
            }
            case "ACCOUNT_HEAD_CREATED" -> {
                inserted = jdbc.update("""
                    INSERT INTO server_account_heads
                      (organization_id,id,code,name_bn,name_en,account_class,normal_side,is_cash_or_bank)
                    VALUES (?,?,?,?,?,?,?,?)
                    ON CONFLICT DO NOTHING
                    """, event.organizationId(), id, p.path("code").asText(), p.path("nameBn").asText(),
                    optionalText(p,"nameEn"), p.path("accountClass").asText(),
                    p.path("normalSide").asText(), p.path("isCashOrBank").asBoolean(false));
            }
            default -> { return null; }
        }
        } catch (IllegalArgumentException ex) {
            return recordDomainConflict(event, actorUserId, "INVALID_MASTER_DATA_PAYLOAD", "Master-data payload contains an invalid identifier or value");
        }
        if (inserted != 1) {
            return recordDomainConflict(event, actorUserId, "MASTER_DATA_DUPLICATE_OR_DEPENDENCY_MISSING",
                "Master data already exists or a required parent record has not synchronized");
        }
        jdbc.update("UPDATE sync_events SET processing_status='APPLIED' WHERE organization_id=? AND event_id=?",
            event.organizationId(), event.eventId());
        return new SyncBatchResponse.EventResult(event.eventId(), "APPLIED", "Master data accepted and applied");
    }

    private String optionalText(com.fasterxml.jackson.databind.JsonNode payload, String field) {
        var value = payload.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }

    private UUID uuidField(com.fasterxml.jackson.databind.JsonNode payload, String field) {
        try { return UUID.fromString(payload.path(field).asText()); }
        catch (Exception ex) { throw new IllegalArgumentException("Invalid UUID field: " + field, ex); }
    }

    private UUID optionalUuidField(com.fasterxml.jackson.databind.JsonNode payload, String field) {
        String value = payload.path(field).asText("");
        return value.isBlank() ? null : UUID.fromString(value);
    }

    private SyncBatchResponse.EventResult recordDomainConflict(
        SyncEventRequest event, UUID actorUserId, String code, String message
    ) {
        jdbc.update("UPDATE sync_events SET processing_status='CONFLICT' WHERE organization_id=? AND event_id=?",
            event.organizationId(), event.eventId());
        jdbc.update("""
            INSERT INTO sync_conflicts
              (organization_id,event_id,branch_id,conflict_code,client_payload_hash)
            SELECT organization_id,event_id,branch_id,?,payload_sha256
            FROM sync_events WHERE organization_id=? AND event_id=?
            ON CONFLICT (organization_id,event_id,conflict_code) WHERE status='OPEN' DO NOTHING
            """, code, event.organizationId(), event.eventId());
        jdbc.update("""
            INSERT INTO server_audit_logs
              (organization_id,branch_id,actor_user_id,device_id,action,resource_type,resource_id,correlation_id,details)
            VALUES (?,?,?,?,'MASTER_DATA_CONFLICT',?,?,?,?::jsonb)
            """, event.organizationId(), event.branchId(), actorUserId, event.deviceId(),
            event.aggregateType(), event.aggregateId(), event.eventId(), writeJson(Map.of("code", code, "message", message)));
        return new SyncBatchResponse.EventResult(event.eventId(), "CONFLICT", message);
    }

    private SyncBatchResponse.EventResult applyBranchTransfer(SyncEventRequest event, UUID actorUserId) {
        String type = event.eventType();
        if (!Set.of("CASH_TRANSFER_INITIATED", "CASH_TRANSFER_RECEIVED", "CASH_TRANSFER_CANCELLED").contains(type)) return null;
        var payload = event.payload();
        UUID transferId;
        try {
            transferId = UUID.fromString(payload.path("transferId").asText(event.aggregateId().toString()));
        } catch (Exception ex) {
            return recordTransferConflict(event, actorUserId, "INVALID_TRANSFER_ID", "Transfer ID is invalid");
        }
        if (!transferId.equals(event.aggregateId())) {
            return recordTransferConflict(event, actorUserId, "TRANSFER_ID_MISMATCH", "Transfer ID does not match event aggregate ID");
        }

        UUID sourceBranch;
        UUID destinationBranch;
        long amount;
        if ("CASH_TRANSFER_INITIATED".equals(type)) {
            try {
                sourceBranch = UUID.fromString(payload.path("sourceBranchId").asText());
                destinationBranch = UUID.fromString(payload.path("destinationBranchId").asText());
                amount = payload.path("amountPoisha").asLong(-1);
                if (amount <= 0 || sourceBranch.equals(destinationBranch)) throw new IllegalArgumentException();
            } catch (Exception ex) {
                return recordTransferConflict(event, actorUserId, "INVALID_TRANSFER_PAYLOAD", "Transfer initiation requires valid source/destination branches and a positive amount");
            }
            if (!event.branchId().equals(sourceBranch)) {
                return recordTransferConflict(event, actorUserId, "INVALID_TRANSFER_SOURCE", "Initiation must be recorded by the source branch");
            }
            Boolean branchesExist = jdbc.queryForObject("""
                SELECT EXISTS (
                  SELECT 1 FROM branches s JOIN branches d ON d.organization_id=s.organization_id
                  WHERE s.organization_id=? AND s.id=? AND d.id=?
                    AND s.status='ACTIVE' AND d.status='ACTIVE'
                )
                """, Boolean.class, event.organizationId(), sourceBranch, destinationBranch);
            if (!Boolean.TRUE.equals(branchesExist)) {
                return recordTransferConflict(event, actorUserId, "TRANSFER_BRANCH_INVALID", "Source or destination branch is inactive or outside the organization");
            }
            if (!hasSufficientBalance(event.organizationId(), sourceBranch, "CASH_ON_HAND", amount)) {
                return recordTransferConflict(event, actorUserId, "INSUFFICIENT_BRANCH_CASH",
                    "Source branch cash balance is insufficient; record or reconcile its opening cash first");
            }
            int inserted = jdbc.update("""
                INSERT INTO branch_transfer_sync
                  (organization_id,transfer_id,source_branch_id,destination_branch_id,amount_paisa,
                   description,status,created_event_id,created_at)
                VALUES (?,?,?,?,?,?,'PENDING',?,?)
                ON CONFLICT (organization_id,transfer_id) DO NOTHING
                """, event.organizationId(), transferId, sourceBranch, destinationBranch,
                amount, payload.path("description").asText(""), event.eventId(), Timestamp.from(event.occurredAt()));
            if (inserted != 1) {
                return recordTransferConflict(event, actorUserId, "TRANSFER_ALREADY_EXISTS", "Transfer ID already exists on the server");
            }
            postBalancedJournal(event, sourceBranch, "TRANSFER_INITIATED",
                "INTER_BRANCH_RECEIVABLE", "CASH_ON_HAND", amount, true);
            jdbc.update("UPDATE sync_events SET processing_status='APPLIED' WHERE organization_id=? AND event_id=?",
                event.organizationId(), event.eventId());
            return new SyncBatchResponse.EventResult(event.eventId(), "APPLIED", "Branch transfer initiated and source journal posted");
        }

        Map<String, Object> transfer;
        try {
            transfer = jdbc.queryForMap("""
                SELECT source_branch_id,destination_branch_id,amount_paisa
                FROM branch_transfer_sync
                WHERE organization_id=? AND transfer_id=? FOR UPDATE
                """, event.organizationId(), transferId);
            sourceBranch = (UUID) transfer.get("source_branch_id");
            destinationBranch = (UUID) transfer.get("destination_branch_id");
            amount = ((Number) transfer.get("amount_paisa")).longValue();
        } catch (Exception ex) {
            return recordTransferConflict(event, actorUserId, "TRANSFER_NOT_FOUND", "The source branch has not synchronized this transfer yet");
        }
        long submittedAmount = payload.path("amountPoisha").asLong(amount);
        if (submittedAmount != amount) {
            return recordTransferConflict(event, actorUserId, "TRANSFER_AMOUNT_MISMATCH", "Transfer amount does not match the original instruction");
        }

        if ("CASH_TRANSFER_RECEIVED".equals(type)) {
            if (!event.branchId().equals(destinationBranch)) {
                return recordTransferConflict(event, actorUserId, "INVALID_TRANSFER_DESTINATION", "Receipt must be confirmed by the destination branch");
            }
            int updated = jdbc.update("""
                UPDATE branch_transfer_sync
                SET status='RECEIVED', received_event_id=?, received_at=?
                WHERE organization_id=? AND transfer_id=? AND status='PENDING'
                """, event.eventId(), Timestamp.from(event.occurredAt()), event.organizationId(), transferId);
            if (updated != 1) {
                return recordTransferConflict(event, actorUserId, "TRANSFER_NOT_RECEIVABLE", "Transfer is no longer pending");
            }
            postBalancedJournal(event, destinationBranch, "TRANSFER_RECEIVED",
                "CASH_ON_HAND", "INTER_BRANCH_PAYABLE", amount, true);
            jdbc.update("UPDATE sync_events SET processing_status='APPLIED' WHERE organization_id=? AND event_id=?",
                event.organizationId(), event.eventId());
            return new SyncBatchResponse.EventResult(event.eventId(), "APPLIED", "Branch transfer receipt confirmed and destination journal posted");
        }

        if (!event.branchId().equals(sourceBranch)) {
            return recordTransferConflict(event, actorUserId, "INVALID_TRANSFER_CANCELLATION_BRANCH", "Only the source branch may cancel a pending transfer");
        }
        int updated = jdbc.update("""
            UPDATE branch_transfer_sync
            SET status='CANCELLED', cancelled_event_id=?, cancelled_at=?
            WHERE organization_id=? AND transfer_id=? AND status='PENDING'
            """, event.eventId(), Timestamp.from(event.occurredAt()), event.organizationId(), transferId);
        if (updated != 1) {
            return recordTransferConflict(event, actorUserId, "TRANSFER_NOT_CANCELLABLE", "Only a pending transfer can be cancelled");
        }
        postBalancedJournal(event, sourceBranch, "TRANSFER_CANCELLED",
            "CASH_ON_HAND", "INTER_BRANCH_RECEIVABLE", amount, true);
        jdbc.update("UPDATE sync_events SET processing_status='APPLIED' WHERE organization_id=? AND event_id=?",
            event.organizationId(), event.eventId());
        return new SyncBatchResponse.EventResult(event.eventId(), "APPLIED", "Branch transfer cancelled and reversal journal posted");
    }

    private void postBalancedJournal(
        SyncEventRequest event, UUID branchId, String journalType,
        String debitAccountCode, String creditAccountCode, long amount, boolean validateBalance
    ) {
        if (amount <= 0) throw new IllegalArgumentException("Journal amount must be positive");
        UUID debitAccount = ensureSystemAccount(event.organizationId(), branchId, debitAccountCode);
        UUID creditAccount = ensureSystemAccount(event.organizationId(), branchId, creditAccountCode);
        UUID journalId = jdbc.queryForObject("""
            INSERT INTO server_journal_entries
              (organization_id,branch_id,event_id,journal_type,narration,occurred_at)
            VALUES (?,?,?,?,?,?) RETURNING id
            """, UUID.class, event.organizationId(), branchId, event.eventId(), journalType,
            event.payload().path("description").asText(event.eventType()), Timestamp.from(event.occurredAt()));
        jdbc.update("""
            INSERT INTO server_journal_lines
              (organization_id,journal_entry_id,account_id,debit_paisa,credit_paisa)
            VALUES (?,?,?, ?,0),(?,?,?,0,?)
            """, event.organizationId(), journalId, debitAccount, amount,
            event.organizationId(), journalId, creditAccount, amount);
        if (validateBalance) {
            Boolean balanced = jdbc.queryForObject("""
                SELECT COALESCE(SUM(debit_paisa),0)=COALESCE(SUM(credit_paisa),0)
                FROM server_journal_lines WHERE organization_id=? AND journal_entry_id=?
                """, Boolean.class, event.organizationId(), journalId);
            if (!Boolean.TRUE.equals(balanced)) {
                throw new IllegalStateException("Server journal is not balanced");
            }
        }
        Map<UUID, long[]> movements = new HashMap<>();
        movements.put(debitAccount, new long[]{amount, 0});
        movements.put(creditAccount, new long[]{0, amount});
        applyAccountMovements(event.organizationId(), movements);
    }

    private boolean hasSufficientBalance(UUID organizationId, UUID branchId, String accountCode, long amount) {
        UUID accountId = ensureSystemAccount(organizationId, branchId, accountCode);
        Long balance = jdbc.queryForObject("""
            SELECT balance_paisa FROM server_ledger_accounts
            WHERE organization_id=? AND id=? AND is_active=TRUE FOR UPDATE
            """, Long.class, organizationId, accountId);
        return balance != null && balance >= amount;
    }

    private void applyAccountMovements(UUID organizationId, Map<UUID, long[]> movements) {
        List<UUID> accountIds = movements.keySet().stream()
            .sorted(Comparator.comparing(UUID::toString)).toList();
        for (UUID accountId : accountIds) {
            long[] movement = movements.get(accountId);
            String accountClass = jdbc.queryForObject("""
                SELECT account_class FROM server_ledger_accounts
                WHERE organization_id=? AND id=? AND is_active=TRUE FOR UPDATE
                """, String.class, organizationId, accountId);
            boolean debitNormal = accountClass == null || Set.of("ASSET", "EXPENSE").contains(accountClass);
            long delta = debitNormal
                ? Math.subtractExact(movement[0], movement[1])
                : Math.subtractExact(movement[1], movement[0]);
            int updated;
            if (delta < 0) {
                updated = jdbc.update("""
                    UPDATE server_ledger_accounts
                    SET balance_paisa=balance_paisa+?
                    WHERE organization_id=? AND id=? AND balance_paisa>=?
                    """, delta, organizationId, accountId, Math.negateExact(delta));
                if (updated != 1) {
                    throw new IllegalStateException("Insufficient normal-side balance for ledger account " + accountId);
                }
            } else {
                updated = jdbc.update("""
                    UPDATE server_ledger_accounts SET balance_paisa=balance_paisa+?
                    WHERE organization_id=? AND id=?
                    """, delta, organizationId, accountId);
                if (updated != 1) throw new IllegalStateException("Ledger account balance update failed");
            }
        }
    }

    private UUID ensureSystemAccount(UUID organizationId, UUID branchId, String code) {
        String name = switch (code) {
            case "CASH_ON_HAND" -> "Cash on hand";
            case "INTER_BRANCH_RECEIVABLE" -> "Inter-branch receivable";
            case "INTER_BRANCH_PAYABLE" -> "Inter-branch payable";
            case "SAVINGS_LIABILITY" -> "Member savings liability";
            case "LOAN_PRINCIPAL_RECEIVABLE" -> "Loan principal receivable";
            case "LOAN_INTEREST_INCOME" -> "Loan interest income";
            case "OPENING_EQUITY" -> "Opening balance equity";
            case "OPERATING_EXPENSE" -> "Operating expenses";
            case "BANK_ACCOUNT" -> "Bank account";
            default -> throw new IllegalArgumentException("Unsupported system account code");
        };
        String accountClass = Set.of("INTER_BRANCH_PAYABLE", "SAVINGS_LIABILITY").contains(code) ? "LIABILITY"
            : "LOAN_INTEREST_INCOME".equals(code) ? "INCOME"
            : "OPENING_EQUITY".equals(code) ? "EQUITY"
            : "OPERATING_EXPENSE".equals(code) ? "EXPENSE" : "ASSET";
        jdbc.update("""
            INSERT INTO server_ledger_accounts
              (organization_id,branch_id,account_code,account_name,account_class,is_system)
            VALUES (?,?,?,?,?,TRUE)
            ON CONFLICT (organization_id,branch_id,account_code) DO NOTHING
            """, organizationId, branchId, code, name, accountClass);
        return jdbc.queryForObject("""
            SELECT id FROM server_ledger_accounts
            WHERE organization_id=? AND branch_id=? AND account_code=? AND is_active=TRUE
            """, UUID.class, organizationId, branchId, code);
    }

    private SyncBatchResponse.EventResult recordTransferConflict(
        SyncEventRequest event, UUID actorUserId, String code, String message
    ) {
        jdbc.update("UPDATE sync_events SET processing_status='CONFLICT' WHERE organization_id=? AND event_id=?",
            event.organizationId(), event.eventId());
        jdbc.update("""
            INSERT INTO sync_conflicts
              (organization_id,event_id,branch_id,conflict_code,client_payload_hash)
            SELECT organization_id,event_id,branch_id,?,payload_sha256
            FROM sync_events WHERE organization_id=? AND event_id=?
            ON CONFLICT (organization_id,event_id,conflict_code) WHERE status='OPEN' DO NOTHING
            """, code, event.organizationId(), event.eventId());
        jdbc.update("""
            INSERT INTO server_audit_logs
              (organization_id,branch_id,actor_user_id,device_id,action,resource_type,resource_id,correlation_id,details)
            VALUES (?,?,?,?,'BRANCH_TRANSFER_CONFLICT','BRANCH_TRANSFER',?,?,?::jsonb)
            """, event.organizationId(), event.branchId(), actorUserId, event.deviceId(),
            event.aggregateId(), event.eventId(), writeJson(Map.of("code", code, "message", message)));
        return new SyncBatchResponse.EventResult(event.eventId(), "CONFLICT", message);
    }

    public bd.uoms.server.api.BranchTransferSnapshotResponse branchTransfers(Jwt jwt, UUID branchId) {
        UUID org = claimUuid(jwt, "organization_id");
        UUID user = claimUuid(jwt, "user_id");
        UUID device = claimUuid(jwt, "device_id");
        List<String> branches = jwt.getClaimAsStringList("branch_ids") == null
            ? List.of() : jwt.getClaimAsStringList("branch_ids");
        if (!branches.contains(branchId.toString())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Branch is outside token scope");
        }
        Boolean authorized = jdbc.queryForObject("""
            SELECT EXISTS (
              SELECT 1 FROM registered_devices d
              JOIN app_users u ON u.id=d.user_id AND u.organization_id=d.organization_id
              JOIN user_branch_roles r ON r.organization_id=d.organization_id AND r.user_id=d.user_id
              JOIN branches b ON b.organization_id=r.organization_id AND b.id=r.branch_id
              WHERE d.id=? AND d.organization_id=? AND d.user_id=? AND d.status='ACTIVE'
                AND u.status='ACTIVE' AND b.status='ACTIVE' AND r.branch_id=?
            )
            """, Boolean.class, device, org, user, branchId);
        if (!Boolean.TRUE.equals(authorized)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Device or user is not authorized for this branch");
        }
        List<bd.uoms.server.api.BranchTransferSnapshotResponse.Transfer> transfers = jdbc.query("""
            SELECT transfer_id,source_branch_id,destination_branch_id,amount_paisa,description,status,
                   created_at,received_at,cancelled_at
            FROM branch_transfer_sync
            WHERE organization_id=? AND (source_branch_id=? OR destination_branch_id=?)
            ORDER BY created_at DESC
            LIMIT 500
            """, (rs, row) -> new bd.uoms.server.api.BranchTransferSnapshotResponse.Transfer(
                rs.getObject("transfer_id", UUID.class),
                rs.getObject("source_branch_id", UUID.class),
                rs.getObject("destination_branch_id", UUID.class),
                rs.getLong("amount_paisa"),
                rs.getString("description"),
                rs.getString("status"),
                rs.getTimestamp("created_at").toInstant(),
                rs.getTimestamp("received_at") == null ? null : rs.getTimestamp("received_at").toInstant(),
                rs.getTimestamp("cancelled_at") == null ? null : rs.getTimestamp("cancelled_at").toInstant()
            ), org, branchId, branchId);
        return new bd.uoms.server.api.BranchTransferSnapshotResponse(transfers);
    }

    public bd.uoms.server.api.BootstrapResponse bootstrap(Jwt jwt) {
        UUID orgId = claimUuid(jwt, "organization_id");
        UUID userId = claimUuid(jwt, "user_id");
        UUID deviceId = claimUuid(jwt, "device_id");
        try {
            Map<String, Object> org = jdbc.queryForMap("""
                SELECT id,code,name_bn,name_en FROM organizations WHERE id=? AND status='ACTIVE'
                """, orgId);
            Map<String, Object> identity = jdbc.queryForMap("""
                SELECT u.id AS user_id,u.username,u.display_name,d.id AS device_id,d.status AS device_status
                FROM app_users u
                JOIN registered_devices d ON d.organization_id=u.organization_id AND d.user_id=u.id
                WHERE u.organization_id=? AND u.id=? AND u.status='ACTIVE'
                  AND d.id=? AND d.status='ACTIVE'
                """, orgId, userId, deviceId);
            List<String> tokenBranches = jwt.getClaimAsStringList("branch_ids") == null
                ? List.of() : jwt.getClaimAsStringList("branch_ids");
            record BranchRoleRow(UUID id, String code, String nameBn, String nameEn, String role) {}
            List<BranchRoleRow> rows = jdbc.query("""
                SELECT b.id,b.code,b.name_bn,b.name_en,r.role_code
                FROM branches b
                JOIN user_branch_roles r ON r.organization_id=b.organization_id AND r.branch_id=b.id
                WHERE b.organization_id=? AND r.user_id=? AND b.status='ACTIVE'
                ORDER BY b.code,r.role_code
                """, (rs, row) -> new BranchRoleRow(
                    rs.getObject("id", UUID.class), rs.getString("code"),
                    rs.getString("name_bn"), rs.getString("name_en"), rs.getString("role_code")
                ), orgId, userId);
            Map<UUID, List<String>> rolesByBranch = new LinkedHashMap<>();
            Map<UUID, BranchRoleRow> branchDetails = new LinkedHashMap<>();
            for (BranchRoleRow row : rows) {
                if (!tokenBranches.contains(row.id().toString())) continue;
                branchDetails.putIfAbsent(row.id(), row);
                rolesByBranch.computeIfAbsent(row.id(), ignored -> new ArrayList<>()).add(row.role());
            }
            List<bd.uoms.server.api.BootstrapResponse.Branch> branches = branchDetails.values().stream()
                .map(row -> new bd.uoms.server.api.BootstrapResponse.Branch(
                    row.id(), row.code(), row.nameBn(), row.nameEn(), rolesByBranch.get(row.id())))
                .toList();
            if (branches.isEmpty()) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "No active branch memberships are available in this token");
            }
            jdbc.update("UPDATE registered_devices SET last_seen_at=now() WHERE id=? AND organization_id=?",
                deviceId, orgId);
            return new bd.uoms.server.api.BootstrapResponse(
                new bd.uoms.server.api.BootstrapResponse.Organization(
                    (UUID) org.get("id"), (String) org.get("code"),
                    (String) org.get("name_bn"), (String) org.get("name_en")),
                new bd.uoms.server.api.BootstrapResponse.User(
                    (UUID) identity.get("user_id"), (String) identity.get("username"),
                    (String) identity.get("display_name")),
                new bd.uoms.server.api.BootstrapResponse.Device(
                    (UUID) identity.get("device_id"), (String) identity.get("device_status")),
                branches, java.time.Instant.now(), 1, "0.1.0"
            );
        } catch (org.springframework.dao.EmptyResultDataAccessException ex) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Organization, user or registered device is inactive or unavailable");
        }
    }

    public bd.uoms.server.api.SyncChangeResponse changes(Jwt jwt, UUID branchId, long afterSequence, int requestedLimit) {
        if (afterSequence < 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cursor must be zero or greater");
        int limit = Math.max(1, Math.min(requestedLimit, 200));
        UUID org = claimUuid(jwt, "organization_id");
        UUID user = claimUuid(jwt, "user_id");
        UUID device = claimUuid(jwt, "device_id");
        List<String> branchClaims = jwt.getClaimAsStringList("branch_ids") == null
            ? List.of() : jwt.getClaimAsStringList("branch_ids");
        if (!branchClaims.contains(branchId.toString())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Branch is outside token scope");
        }
        Boolean authorized = jdbc.queryForObject("""
            SELECT EXISTS (
              SELECT 1 FROM registered_devices d
              JOIN app_users u ON u.id=d.user_id AND u.organization_id=d.organization_id
              JOIN user_branch_roles r ON r.organization_id=d.organization_id AND r.user_id=d.user_id
              JOIN branches b ON b.organization_id=r.organization_id AND b.id=r.branch_id
              WHERE d.id=? AND d.organization_id=? AND d.user_id=? AND d.status='ACTIVE'
                AND u.status='ACTIVE' AND b.status='ACTIVE' AND r.branch_id=?
            )
            """, Boolean.class, device, org, user, branchId);
        if (!Boolean.TRUE.equals(authorized)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Device or user is not authorized for this branch");
        }
        List<bd.uoms.server.api.SyncChangeResponse.Change> rows = jdbc.query("""
            SELECT event_id, branch_id, aggregate_type, aggregate_id, event_type,
                   schema_version, client_occurred_at, server_sequence, processing_status, payload::text AS payload
            FROM sync_events
            WHERE organization_id=? AND branch_id=? AND server_sequence>?
            ORDER BY server_sequence
            LIMIT ?
            """, (rs, row) -> {
                try {
                    return new bd.uoms.server.api.SyncChangeResponse.Change(
                        rs.getObject("event_id", UUID.class),
                        rs.getObject("branch_id", UUID.class),
                        rs.getString("aggregate_type"),
                        rs.getObject("aggregate_id", UUID.class),
                        rs.getString("event_type"),
                        rs.getInt("schema_version"),
                        rs.getTimestamp("client_occurred_at").toInstant(),
                        rs.getLong("server_sequence"),
                        rs.getString("processing_status"),
                        canonicalMapper.readTree(rs.getString("payload"))
                    );
                } catch (JsonProcessingException ex) {
                    throw new IllegalStateException("Stored sync payload is invalid JSON", ex);
                }
            }, org, branchId, afterSequence, limit + 1);
        boolean hasMore = rows.size() > limit;
        List<bd.uoms.server.api.SyncChangeResponse.Change> page = hasMore
            ? new ArrayList<>(rows.subList(0, limit)) : rows;
        long nextCursor = page.isEmpty() ? afterSequence : page.get(page.size() - 1).serverSequence();
        return new bd.uoms.server.api.SyncChangeResponse(nextCursor, hasMore, page);
    }

    private UUID claimUuid(Jwt jwt, String name) {
        try { return UUID.fromString(jwt.getClaimAsString(name)); }
        catch (Exception ex) { throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Required token claim missing: " + name); }
    }

    byte[] payloadHash(SyncEventRequest event) {
        try {
            Map<String, Object> envelope = new TreeMap<>();
            envelope.put("aggregateId", event.aggregateId());
            envelope.put("aggregateType", event.aggregateType());
            envelope.put("branchId", event.branchId());
            envelope.put("deviceId", event.deviceId());
            envelope.put("eventId", event.eventId());
            envelope.put("eventType", event.eventType());
            envelope.put("occurredAt", event.occurredAt());
            envelope.put("organizationId", event.organizationId());
            envelope.put("payload", canonicalNode(event.payload()));
            envelope.put("schemaVersion", event.schemaVersion());
            String canonical = canonicalMapper.writeValueAsString(envelope);
            return MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8));
        } catch (JsonProcessingException | NoSuchAlgorithmException ex) {
            throw new IllegalStateException("Unable to hash sync event", ex);
        }
    }

    private Object canonicalNode(com.fasterxml.jackson.databind.JsonNode node) {
        if (node.isObject()) {
            Map<String, Object> sorted = new TreeMap<>();
            node.fields().forEachRemaining(entry -> sorted.put(entry.getKey(), canonicalNode(entry.getValue())));
            return sorted;
        }
        if (node.isArray()) {
            List<Object> values = new ArrayList<>();
            node.forEach(value -> values.add(canonicalNode(value)));
            return values;
        }
        if (node.isNull()) return null;
        if (node.isBoolean()) return node.booleanValue();
        if (node.isNumber()) return node.numberValue();
        return node.asText();
    }

    private String writeJson(Object value) {
        try { return canonicalMapper.writeValueAsString(value); }
        catch (JsonProcessingException ex) { throw new IllegalArgumentException("Invalid event payload", ex); }
    }
}
