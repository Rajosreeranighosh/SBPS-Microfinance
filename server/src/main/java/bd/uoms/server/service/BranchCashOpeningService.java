package bd.uoms.server.service;

import bd.uoms.server.api.CashOpeningRequest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

@Service
public class BranchCashOpeningService {
    private final JdbcTemplate jdbc;

    public BranchCashOpeningService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional
    public CashOpeningResult open(Jwt jwt, UUID branchId, CashOpeningRequest request) {
        UUID organizationId = claim(jwt, "organization_id");
        UUID actorId = claim(jwt, "user_id");
        Boolean admin = jdbc.queryForObject("""
            SELECT EXISTS (
              SELECT 1 FROM user_branch_roles
              WHERE organization_id=? AND user_id=? AND role_code IN ('ORG_ADMIN','SYSTEM_ADMIN')
            )
            """, Boolean.class, organizationId, actorId);
        if (!Boolean.TRUE.equals(admin)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Organization administrator role is required");
        }
        Boolean branchActive = jdbc.queryForObject("""
            SELECT EXISTS (SELECT 1 FROM branches
              WHERE organization_id=? AND id=? AND status='ACTIVE')
            """, Boolean.class, organizationId, branchId);
        if (!Boolean.TRUE.equals(branchActive)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Active branch not found");
        }

        // Serialize concurrent first-time opening requests for this organization/branch.
        jdbc.queryForObject("SELECT pg_advisory_xact_lock(hashtextextended(?::text, 0))",
            Object.class, organizationId + ":" + branchId);
        Boolean alreadyOpened = jdbc.queryForObject("""
            SELECT EXISTS (SELECT 1 FROM server_branch_cash_openings
              WHERE organization_id=? AND branch_id=?)
            """, Boolean.class, organizationId, branchId);
        if (Boolean.TRUE.equals(alreadyOpened)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Branch cash opening has already been recorded");
        }

        UUID cash = ensureAccount(organizationId, branchId, "CASH_ON_HAND", "Cash on hand", "ASSET");
        UUID equity = ensureAccount(organizationId, branchId, "OPENING_EQUITY", "Opening balance equity", "EQUITY");
        UUID journalId = jdbc.queryForObject("""
            INSERT INTO server_journal_entries
              (organization_id,branch_id,event_id,journal_type,narration,occurred_at)
            VALUES (?,?,NULL,'CASH_OPENING',?,now()) RETURNING id
            """, UUID.class, organizationId, branchId, request.narration());
        jdbc.update("""
            INSERT INTO server_journal_lines
              (organization_id,journal_entry_id,account_id,debit_paisa,credit_paisa)
            VALUES (?,?,?, ?,0),(?,?,?,0,?)
            """, organizationId, journalId, cash, request.amountPoisha(),
            organizationId, journalId, equity, request.amountPoisha());
        jdbc.update("UPDATE server_ledger_accounts SET balance_paisa=balance_paisa+? WHERE organization_id=? AND id=?",
            request.amountPoisha(), organizationId, cash);
        jdbc.update("UPDATE server_ledger_accounts SET balance_paisa=balance_paisa+? WHERE organization_id=? AND id=?",
            request.amountPoisha(), organizationId, equity);
        jdbc.update("""
            INSERT INTO server_branch_cash_openings
              (organization_id,branch_id,opening_amount_paisa,journal_entry_id,opened_by,narration)
            VALUES (?,?,?,?,?,?)
            """, organizationId, branchId, request.amountPoisha(), journalId, actorId, request.narration());
        jdbc.update("""
            INSERT INTO server_audit_logs
              (organization_id,branch_id,actor_user_id,action,resource_type,resource_id,correlation_id,details)
            VALUES (?,?,?,'BRANCH_CASH_OPENING_RECORDED','BRANCH_CASH_OPENING',?,?,jsonb_build_object('amountPoisha',?))
            """, organizationId, branchId, actorId, branchId, journalId, request.amountPoisha());
        return new CashOpeningResult(branchId, journalId, request.amountPoisha(), "RECORDED");
    }

    private UUID ensureAccount(UUID org, UUID branch, String code, String name, String accountClass) {
        jdbc.update("""
            INSERT INTO server_ledger_accounts
              (organization_id,branch_id,account_code,account_name,account_class,is_system)
            VALUES (?,?,?,?,?,TRUE)
            ON CONFLICT (organization_id,branch_id,account_code) DO NOTHING
            """, org, branch, code, name, accountClass);
        return jdbc.queryForObject("""
            SELECT id FROM server_ledger_accounts
            WHERE organization_id=? AND branch_id=? AND account_code=? AND is_active=TRUE
            FOR UPDATE
            """, UUID.class, org, branch, code);
    }

    private UUID claim(Jwt jwt, String key) {
        try { return UUID.fromString(jwt.getClaimAsString(key)); }
        catch (Exception ex) { throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Required token claim missing: " + key); }
    }

    public record CashOpeningResult(UUID branchId, UUID journalEntryId, long amountPoisha, String status) {}
}
