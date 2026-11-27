-- Server-side immutable double-entry ledger foundation.
CREATE TABLE server_ledger_accounts (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  organization_id UUID NOT NULL REFERENCES organizations(id),
  branch_id UUID NOT NULL,
  account_code VARCHAR(80) NOT NULL,
  account_name VARCHAR(160) NOT NULL,
  account_class VARCHAR(20) NOT NULL CHECK (account_class IN ('ASSET','LIABILITY','EQUITY','INCOME','EXPENSE')),
  is_system BOOLEAN NOT NULL DEFAULT TRUE,
  is_active BOOLEAN NOT NULL DEFAULT TRUE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (organization_id, branch_id, account_code),
  FOREIGN KEY (organization_id, branch_id) REFERENCES branches(organization_id, id)
);

CREATE TABLE server_journal_entries (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  organization_id UUID NOT NULL REFERENCES organizations(id),
  branch_id UUID NOT NULL,
  event_id UUID NOT NULL,
  journal_type VARCHAR(80) NOT NULL,
  narration TEXT NOT NULL DEFAULT '',
  occurred_at TIMESTAMPTZ NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (organization_id, event_id),
  FOREIGN KEY (organization_id, branch_id) REFERENCES branches(organization_id, id),
  FOREIGN KEY (organization_id, event_id) REFERENCES sync_events(organization_id, event_id)
);

CREATE TABLE server_journal_lines (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  organization_id UUID NOT NULL REFERENCES organizations(id),
  journal_entry_id UUID NOT NULL REFERENCES server_journal_entries(id),
  account_id UUID NOT NULL REFERENCES server_ledger_accounts(id),
  debit_paisa BIGINT NOT NULL DEFAULT 0 CHECK (debit_paisa >= 0),
  credit_paisa BIGINT NOT NULL DEFAULT 0 CHECK (credit_paisa >= 0),
  CHECK ((debit_paisa > 0 AND credit_paisa = 0) OR (credit_paisa > 0 AND debit_paisa = 0))
);

CREATE INDEX server_journal_entries_branch_date_idx
  ON server_journal_entries(organization_id, branch_id, occurred_at, id);
CREATE INDEX server_journal_lines_account_idx
  ON server_journal_lines(organization_id, account_id, journal_entry_id);
