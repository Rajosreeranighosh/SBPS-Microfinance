package bd.uoms.server.api;

import jakarta.validation.constraints.NotNull;
import java.util.UUID;

public record DeviceProvisionRequest(
    @NotNull UUID userId,
    @NotNull UUID deviceId,
    String devicePublicKeyBase64
) {}
