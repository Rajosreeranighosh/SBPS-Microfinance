-- Reconstruct current normal-side balances from all journals posted before
-- balance enforcement was introduced. Keep signed historical deficits visible;
-- new postings may increase a deficit but cannot deepen it.
ALTER TABLE server_ledger_accounts
  DROP CONSTRAINT IF EXISTS server_ledger_accounts_balance_paisa_check;

UPDATE server_ledger_accounts a
SET balance_paisa = COALESCE((
  SELECT CASE
    WHEN a.account_class IN ('ASSET','EXPENSE')
      THEN SUM(l.debit_paisa - l.credit_paisa)
    ELSE SUM(l.credit_paisa - l.debit_paisa)
  END
  FROM server_journal_lines l
  JOIN server_journal_entries j
    ON j.organization_id=l.organization_id AND j.id=l.journal_entry_id
  WHERE l.organization_id=a.organization_id AND l.account_id=a.id
), 0);
