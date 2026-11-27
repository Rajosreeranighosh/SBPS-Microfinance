package bd.uoms.server.api;

import bd.uoms.server.service.SyncIngestService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/sync")
public class SyncController {
    private final SyncIngestService service;

    public SyncController(SyncIngestService service) { this.service = service; }

    @GetMapping("/transfers")
    public ResponseEntity<BranchTransferSnapshotResponse> transfers(
        @AuthenticationPrincipal Jwt jwt,
        @RequestParam UUID branchId
    ) {
        return ResponseEntity.ok(service.branchTransfers(jwt, branchId));
    }

    @GetMapping("/changes")
    public ResponseEntity<SyncChangeResponse> changes(
        @AuthenticationPrincipal Jwt jwt,
        @RequestParam UUID branchId,
        @RequestParam(defaultValue = "0") long afterSequence,
        @RequestParam(defaultValue = "100") int limit
    ) {
        return ResponseEntity.ok(service.changes(jwt, branchId, afterSequence, limit));
    }

    @PostMapping("/events")
    public ResponseEntity<SyncBatchResponse> ingest(
        @AuthenticationPrincipal Jwt jwt,
        @Valid @RequestBody SyncBatchRequest request
    ) {
        return ResponseEntity.ok(service.ingest(jwt, request));
    }
}
