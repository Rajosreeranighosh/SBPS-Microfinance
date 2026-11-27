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
            SyncBatchResponse.EventResult transferResult = applyBranchTransfer(event, claimUser);
            if (transferResult != null) {
                results.add(transferResult);
            } else {
                results.add(new SyncBatchResponse.EventResult(event.eventId(), "ACCEPTED", "Stored; domain application is pending"));
            }
        }
        return new SyncBatchResponse(results);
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
            postTransferJournal(event, sourceBranch, "TRANSFER_INITIATED",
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
            postTransferJournal(event, destinationBranch, "TRANSFER_RECEIVED",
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
        postTransferJournal(event, sourceBranch, "TRANSFER_CANCELLED",
            "CASH_ON_HAND", "INTER_BRANCH_RECEIVABLE", amount, true);
        jdbc.update("UPDATE sync_events SET processing_status='APPLIED' WHERE organization_id=? AND event_id=?",
            event.organizationId(), event.eventId());
        return new SyncBatchResponse.EventResult(event.eventId(), "APPLIED", "Branch transfer cancelled and reversal journal posted");
    }

    private void postTransferJournal(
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
            event.payload().path("description").asText("Inter-branch cash transfer"), Timestamp.from(event.occurredAt()));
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
    }

    private UUID ensureSystemAccount(UUID organizationId, UUID branchId, String code) {
        String name = switch (code) {
            case "CASH_ON_HAND" -> "Cash on hand";
            case "INTER_BRANCH_RECEIVABLE" -> "Inter-branch receivable";
            case "INTER_BRANCH_PAYABLE" -> "Inter-branch payable";
            default -> throw new IllegalArgumentException("Unsupported system account code");
        };
        String accountClass = "INTER_BRANCH_PAYABLE".equals(code) ? "LIABILITY" : "ASSET";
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
