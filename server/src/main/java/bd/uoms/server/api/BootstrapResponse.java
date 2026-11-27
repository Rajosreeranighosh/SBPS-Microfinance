package bd.uoms.server.api;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record BootstrapResponse(
    Organization organization,
    User user,
    Device device,
    List<Branch> branches,
    Instant serverTime,
    int syncSchemaVersion,
    String minimumClientVersion
) {
    public record Organization(UUID id, String code, String nameBn, String nameEn) {}
    public record User(UUID id, String username, String displayName) {}
    public record Device(UUID id, String status) {}
    public record Branch(UUID id, String code, String nameBn, String nameEn, List<String> roles) {}
}
