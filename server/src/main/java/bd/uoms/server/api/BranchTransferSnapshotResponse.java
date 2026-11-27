package bd.uoms.server.api;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record BranchTransferSnapshotResponse(List<Transfer> transfers) {
    public record Transfer(
        UUID transferId,
        UUID sourceBranchId,
        UUID destinationBranchId,
        long amountPoisha,
        String description,
        String status,
        Instant createdAt,
        Instant receivedAt,
        Instant cancelledAt
    ) {}
}
