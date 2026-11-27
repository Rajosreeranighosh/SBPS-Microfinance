package bd.uoms.server.api;

import bd.uoms.server.service.SyncIngestService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class BootstrapController {
    private final SyncIngestService service;

    public BootstrapController(SyncIngestService service) {
        this.service = service;
    }

    @GetMapping("/bootstrap")
    public ResponseEntity<BootstrapResponse> bootstrap(@AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok(service.bootstrap(jwt));
    }
}
