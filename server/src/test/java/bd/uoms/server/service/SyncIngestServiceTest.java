package bd.uoms.server.service;

import bd.uoms.server.api.SyncBatchRequest;
import bd.uoms.server.api.SyncBatchResponse;
import bd.uoms.server.api.SyncEventRequest;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class SyncIngestServiceTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final SyncIngestService service = new SyncIngestService(jdbc, new ObjectMapper().findAndRegisterModules());

    @Test
    void acceptsAuthorizedEventAndPersistsAuditRecord() throws Exception {
        UUID org = UUID.randomUUID();
        UUID user = UUID.randomUUID();
        UUID device = UUID.randomUUID();
        UUID branch = UUID.randomUUID();
        when(jdbc.queryForObject(anyString(), eq(Boolean.class), any(Object[].class))).thenReturn(true);
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);

        SyncEventRequest event = new SyncEventRequest(
            UUID.randomUUID(), device, org, branch, "LOAN_REPAYMENT",
            UUID.randomUUID(), "LOAN_REPAYMENT_RECORDED", 1, Instant.now(),
            new ObjectMapper().readTree("{\"amountPoisha\":25000}")
        );

        SyncBatchResponse response = service.ingest(jwt(org, user, device, branch),
            new SyncBatchRequest(List.of(event)));

        assertEquals("ACCEPTED", response.results().get(0).status());
        verify(jdbc, times(2)).update(anyString(), any(Object[].class));
    }

    @Test
    void rejectsEventOutsideTokenBranchScope() throws Exception {
        UUID org = UUID.randomUUID();
        UUID user = UUID.randomUUID();
        UUID device = UUID.randomUUID();
        UUID allowedBranch = UUID.randomUUID();
        UUID otherBranch = UUID.randomUUID();
        SyncEventRequest event = new SyncEventRequest(
            UUID.randomUUID(), device, org, otherBranch, "MEMBER",
            UUID.randomUUID(), "MEMBER_UPDATED", 1, Instant.now(),
            new ObjectMapper().readTree("{}")
        );

        assertThrows(ResponseStatusException.class,
            () -> service.ingest(jwt(org, user, device, allowedBranch), new SyncBatchRequest(List.of(event))));
        verifyNoInteractions(jdbc);
    }

    private Jwt jwt(UUID org, UUID user, UUID device, UUID branch) {
        return Jwt.withTokenValue("test-token")
            .header("alg", "none")
            .claim("organization_id", org.toString())
            .claim("user_id", user.toString())
            .claim("device_id", device.toString())
            .claim("branch_ids", List.of(branch.toString()))
            .issuedAt(Instant.now())
            .expiresAt(Instant.now().plusSeconds(600))
            .build();
    }
}
