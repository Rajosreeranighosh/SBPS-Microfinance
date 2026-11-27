package bd.uoms.server.api;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;

public record SyncEventRequest(
    @NotNull UUID eventId,
    @NotNull UUID deviceId,
    @NotNull UUID organizationId,
    @NotNull UUID branchId,
    @NotNull @Size(max = 80) String aggregateType,
    @NotNull UUID aggregateId,
    @NotNull @Size(max = 100) String eventType,
    @Positive int schemaVersion,
    @NotNull Instant occurredAt,
    @NotNull JsonNode payload
) {}
