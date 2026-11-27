package bd.uoms.server.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record SyncChangeResponse(long nextCursor, boolean hasMore, List<Change> changes) {
    public record Change(
        UUID eventId,
        UUID branchId,
        String aggregateType,
        UUID aggregateId,
        String eventType,
        int schemaVersion,
        Instant occurredAt,
        long serverSequence,
        String processingStatus,
        JsonNode payload
    ) {}
}
