package bd.uoms.server.service;

import bd.uoms.server.api.DeviceProvisionRequest;
import bd.uoms.server.api.BootstrapResponse;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.Base64;
import java.util.UUID;

@Service
public class DeviceAdminService {
    private final JdbcTemplate jdbc;

    public DeviceAdminService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional
    public BootstrapResponse.Device provision(Jwt jwt, DeviceProvisionRequest request) {
        UUID orgId = claim(jwt, "organization_id");
        UUID actorId = claim(jwt, "user_id");
        Boolean isAdmin = jdbc.queryForObject("""
            SELECT EXISTS (
              SELECT 1 FROM user_branch_roles
              WHERE organization_id=? AND user_id=? AND role_code IN ('ORG_ADMIN','SYSTEM_ADMIN')
            )
            """, Boolean.class, orgId, actorId);
        if (!Boolean.TRUE.equals(isAdmin)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Organization administrator role is required");
        }
        Boolean userValid = jdbc.queryForObject("""
            SELECT EXISTS (
              SELECT 1 FROM app_users u
              WHERE u.organization_id=? AND u.id=? AND u.status='ACTIVE'
                AND EXISTS (SELECT 1 FROM user_branch_roles r WHERE r.organization_id=u.organization_id AND r.user_id=u.id)
            )
            """, Boolean.class, orgId, request.userId());
        if (!Boolean.TRUE.equals(userValid)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Target user is inactive or has no branch membership");
        }
        byte[] publicKey = null;
        if (request.devicePublicKeyBase64() != null && !request.devicePublicKeyBase64().isBlank()) {
            try {
                publicKey = Base64.getDecoder().decode(request.devicePublicKeyBase64());
                if (publicKey.length < 32 || publicKey.length > 4096) throw new IllegalArgumentException();
            } catch (IllegalArgumentException ex) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Device public key must be valid base64 (32 to 4096 bytes)");
            }
        }
        int inserted = jdbc.update("""
            INSERT INTO registered_devices(id,organization_id,user_id,device_public_key,status)
            VALUES (?,?,?,?, 'PENDING')
            ON CONFLICT (id) DO NOTHING
            """, request.deviceId(), orgId, request.userId(), publicKey);
        if (inserted != 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Device ID is already registered");
        }
        audit(orgId, actorId, request.deviceId(), "DEVICE_PROVISIONED", "PENDING");
        return new BootstrapResponse.Device(request.deviceId(), "PENDING");
    }

    @Transactional
    public BootstrapResponse.Device activate(Jwt jwt, UUID deviceId) {
        UUID orgId = claim(jwt, "organization_id");
        UUID actorId = requireAdmin(jwt, orgId);
        int updated = jdbc.update("""
            UPDATE registered_devices SET status='ACTIVE'
            WHERE organization_id=? AND id=? AND status='PENDING'
            """, orgId, deviceId);
        if (updated != 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Device is not pending or does not belong to this organization");
        }
        audit(orgId, actorId, deviceId, "DEVICE_ACTIVATED", "ACTIVE");
        return new BootstrapResponse.Device(deviceId, "ACTIVE");
    }

    @Transactional
    public BootstrapResponse.Device revoke(Jwt jwt, UUID deviceId) {
        UUID orgId = claim(jwt, "organization_id");
        UUID actorId = requireAdmin(jwt, orgId);
        int updated = jdbc.update("""
            UPDATE registered_devices SET status='REVOKED'
            WHERE organization_id=? AND id=? AND status IN ('PENDING','ACTIVE')
            """, orgId, deviceId);
        if (updated != 1) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Device is not registered in this organization");
        }
        audit(orgId, actorId, deviceId, "DEVICE_REVOKED", "REVOKED");
        return new BootstrapResponse.Device(deviceId, "REVOKED");
    }

    private UUID requireAdmin(Jwt jwt, UUID orgId) {
        UUID actorId = claim(jwt, "user_id");
        Boolean isAdmin = jdbc.queryForObject("""
            SELECT EXISTS (
              SELECT 1 FROM user_branch_roles
              WHERE organization_id=? AND user_id=? AND role_code IN ('ORG_ADMIN','SYSTEM_ADMIN')
            )
            """, Boolean.class, orgId, actorId);
        if (!Boolean.TRUE.equals(isAdmin)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Organization administrator role is required");
        }
        return actorId;
    }

    private UUID claim(Jwt jwt, String name) {
        try { return UUID.fromString(jwt.getClaimAsString(name)); }
        catch (Exception ex) { throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Required token claim missing: " + name); }
    }

    private void audit(UUID org, UUID actor, UUID device, String action, String status) {
        jdbc.update("""
            INSERT INTO server_audit_logs
              (organization_id,actor_user_id,action,resource_type,resource_id,correlation_id,details)
            VALUES (?,?,?,'REGISTERED_DEVICE',?,?,?::jsonb)
            """, org, actor, action, device, device,
            "{\\"status\\":\\"" + status + "\\"}");
    }
}
