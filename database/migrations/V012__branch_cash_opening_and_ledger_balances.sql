-- Branch cash opening balances and normal-side ledger balance foundation.
-- Existing journals remain immutable; opening entries are explicit non-sync journals.
ALTER TABLE server_journal_entries ALTER COLUMN event_id DROP NOT NULL;
ALTER TABLE server_journal_entries
  DROP CONSTRAINT IF EXISTS server_journal_entries_organization_id_event_id_fkey;

ALTER TABLE server_ledger_accounts
  ADD COLUMN balance_paisa BIGINT NOT NULL DEFAULT 0 CHECK (balance_paisa >= 0);

CREATE TABLE server_branch_cash_openings (
  organization_id UUID NOT NULL,
  branch_id UUID NOT NULL,
  opening_amount_paisa BIGINT NOT NULL CHECK (opening_amount_paisa > 0),
  journal_entry_id UUID NOT NULL UNIQUE REFERENCES server_journal_entries(id),
  opened_by UUID NOT NULL,
  opened_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  narration TEXT NOT NULL DEFAULT '',
  PRIMARY KEY (organization_id, branch_id),
  FOREIGN KEY (organization_id, branch_id) REFERENCES branches(organization_id, id),
  FOREIGN KEY (organization_id, opened_by) REFERENCES app_users(organization_id, id)
);

CREATE INDEX server_branch_cash_openings_date_idx
  ON server_branch_cash_openings(organization_id, opened_at DESC);
