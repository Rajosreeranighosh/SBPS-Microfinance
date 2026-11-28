package bd.uoms.server.api;

import bd.uoms.server.service.BranchCashOpeningService;
import bd.uoms.server.service.BranchCashOpeningService.CashOpeningResult;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin/branches")
public class BranchCashOpeningController {
    private final BranchCashOpeningService service;

    public BranchCashOpeningController(BranchCashOpeningService service) {
        this.service = service;
    }

    @PostMapping("/{branchId}/cash-opening")
    public ResponseEntity<CashOpeningResult> openCash(
        @AuthenticationPrincipal Jwt jwt,
        @PathVariable UUID branchId,
        @Valid @RequestBody CashOpeningRequest request
    ) {
        return ResponseEntity.ok(service.open(jwt, branchId, request));
    }
}
