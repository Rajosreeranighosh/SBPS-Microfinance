package bd.uoms.server.api;

import bd.uoms.server.service.SyncIngestService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/sync")
public class SyncController {
    private final SyncIngestService service;

    public SyncController(SyncIngestService service) { this.service = service; }

    @PostMapping("/events")
    public ResponseEntity<SyncBatchResponse> ingest(
        @AuthenticationPrincipal Jwt jwt,
        @Valid @RequestBody SyncBatchRequest request
    ) {
        return ResponseEntity.ok(service.ingest(jwt, request));
    }
}
