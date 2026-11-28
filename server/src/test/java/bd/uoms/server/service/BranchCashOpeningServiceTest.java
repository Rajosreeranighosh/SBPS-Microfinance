package bd.uoms.server.service;

import bd.uoms.server.api.CashOpeningRequest;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class BranchCashOpeningServiceTest {
    @Test
    void recordsOneBalancedOpeningJournalAndUpdatesNormalBalances() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        BranchCashOpeningService service = new BranchCashOpeningService(jdbc);
        UUID org = UUID.randomUUID();
        UUID user = UUID.randomUUID();
        UUID branch = UUID.randomUUID();
        UUID cashAccount = UUID.randomUUID();
        UUID equityAccount = UUID.randomUUID();
        UUID journalId = UUID.randomUUID();
        Jwt jwt = Jwt.withTokenValue("test")
            .header("alg", "none")
            .claim("organization_id", org.toString())
            .claim("user_id", user.toString())
            .issuedAt(Instant.now())
            .expiresAt(Instant.now().plusSeconds(300))
            .build();

        when(jdbc.queryForObject(anyString(), eq(Boolean.class), any(Object[].class)))
            .thenReturn(true, true, false);
        when(jdbc.queryForObject(anyString(), eq(UUID.class), any(Object[].class)))
            .thenReturn(cashAccount, equityAccount, journalId);
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);

        var result = service.open(jwt, branch, new CashOpeningRequest(250000L, "Verified opening cash"));

        assertEquals("RECORDED", result.status());
        assertEquals(250000L, result.amountPoisha());
        assertEquals(journalId, result.journalEntryId());
        verify(jdbc).update(contains("INSERT INTO server_journal_lines"),
            eq(org), eq(journalId), eq(cashAccount), eq(250000L),
            eq(org), eq(journalId), eq(equityAccount), eq(250000L));
        verify(jdbc).update(contains("INSERT INTO server_branch_cash_openings"),
            eq(org), eq(branch), eq(250000L), eq(journalId), eq(user), eq("Verified opening cash"));
        verify(jdbc, times(2)).update(contains("SET balance_paisa=balance_paisa+?"),
            eq(250000L), eq(org), any(UUID.class));
    }
}
