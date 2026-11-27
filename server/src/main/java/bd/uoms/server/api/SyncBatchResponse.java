package bd.uoms.server.api;

import java.util.List;
import java.util.UUID;

public record SyncBatchResponse(List<EventResult> results) {
    public record EventResult(UUID eventId, String status, String message) {}
}
