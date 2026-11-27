package bd.uoms.server.service;

import bd.uoms.server.api.DeviceProvisionRequest;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class DeviceAdminServiceTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final DeviceAdminService service = new DeviceAdminService(jdbc);

    @Test
    void refusesProvisioningWithoutOrganizationAdminRole() {
        UUID org = UUID.randomUUID();
        UUID actor = UUID.randomUUID();
        UUID target = UUID.randomUUID();
        UUID device = UUID.randomUUID();
        when(jdbc.queryForObject(anyString(), eq(Boolean.class), any(Object[].class))).thenReturn(false);

        assertThrows(ResponseStatusException.class,
            () -> service.provision(jwt(org, actor), new DeviceProvisionRequest(target, device, null)));
        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }

    @Test
    void provisionsDeviceAsPendingForActiveMember() {
        UUID org = UUID.randomUUID();
        UUID actor = UUID.randomUUID();
        UUID target = UUID.randomUUID();
        UUID device = UUID.randomUUID();
        when(jdbc.queryForObject(anyString(), eq(Boolean.class), any(Object[].class))).thenReturn(true, true);
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);

        var result = service.provision(jwt(org, actor), new DeviceProvisionRequest(target, device, null));

        assertEquals(device, result.id());
        assertEquals("PENDING", result.status());
        verify(jdbc, times(2)).update(anyString(), any(Object[].class));
    }

    private Jwt jwt(UUID org, UUID user) {
        return Jwt.withTokenValue("test-token")
            .header("alg", "none")
            .claim("organization_id", org.toString())
            .claim("user_id", user.toString())
            .issuedAt(Instant.now())
            .expiresAt(Instant.now().plusSeconds(600))
            .build();
    }
}
