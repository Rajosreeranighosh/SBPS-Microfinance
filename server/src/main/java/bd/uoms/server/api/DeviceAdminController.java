package bd.uoms.server.api;

import bd.uoms.server.service.DeviceAdminService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin/devices")
public class DeviceAdminController {
    private final DeviceAdminService service;

    public DeviceAdminController(DeviceAdminService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<BootstrapResponse.Device> provision(
        @AuthenticationPrincipal Jwt jwt,
        @Valid @RequestBody DeviceProvisionRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.provision(jwt, request));
    }

    @PostMapping("/{deviceId}/activate")
    public ResponseEntity<BootstrapResponse.Device> activate(
        @AuthenticationPrincipal Jwt jwt,
        @PathVariable UUID deviceId
    ) {
        return ResponseEntity.ok(service.activate(jwt, deviceId));
    }

    @PostMapping("/{deviceId}/revoke")
    public ResponseEntity<BootstrapResponse.Device> revoke(
        @AuthenticationPrincipal Jwt jwt,
        @PathVariable UUID deviceId
    ) {
        return ResponseEntity.ok(service.revoke(jwt, deviceId));
    }
}
