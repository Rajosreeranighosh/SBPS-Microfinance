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
                  JOIN user_branch_roles r
                    ON r.organization_id=d.organization_id AND r.user_id=d.user_id
                  WHERE d.id=? AND d.organization_id=? AND d.user_id=? AND d.status='ACTIVE'
                    AND r.organization_id=? AND r.user_id=? AND r.branch_id=?
                )
                """, Boolean.class, claimDevice, claimOrg, claimUser, claimOrg, claimUser, event.branchId());
            if (!Boolean.TRUE.equals(membershipValid)) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Device is not active or user lacks branch membership");
            }
            if (event.schemaVersion() != 1) {
                results.add(new SyncBatchResponse.EventResult(event.eventId(), "REJECTED", "Unsupported schema version"));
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
                    results.add(new SyncBatchResponse.EventResult(event.eventId(), "DUPLICATE", "Previously accepted"));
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
            results.add(new SyncBatchResponse.EventResult(event.eventId(), "ACCEPTED", "Stored; domain application is pending"));
        }
        return new SyncBatchResponse(results);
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
              WHERE d.id=? AND d.organization_id=? AND d.user_id=? AND d.status='ACTIVE'
                AND u.status='ACTIVE' AND r.branch_id=?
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

    private byte[] payloadHash(SyncEventRequest event) {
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
