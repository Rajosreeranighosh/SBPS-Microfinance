CREATE TABLE server_savings_transactions (
  organization_id UUID NOT NULL REFERENCES organizations(id),
  id UUID NOT NULL,
  branch_id UUID NOT NULL,
  account_id UUID NOT NULL,
  member_id UUID NOT NULL,
  event_id UUID NOT NULL,
  transaction_type VARCHAR(20) NOT NULL CHECK (transaction_type IN ('DEPOSIT','WITHDRAWAL')),
  amount_paisa BIGINT NOT NULL CHECK (amount_paisa > 0),
  balance_after_paisa BIGINT NOT NULL CHECK (balance_after_paisa >= 0),
  idempotency_key VARCHAR(120) NOT NULL,
  occurred_at TIMESTAMPTZ NOT NULL,
  PRIMARY KEY (organization_id,id),
  UNIQUE (organization_id,idempotency_key),
  UNIQUE (organization_id,event_id),
  FOREIGN KEY (organization_id,branch_id) REFERENCES branches(organization_id,id),
  FOREIGN KEY (organization_id,account_id) REFERENCES server_savings_accounts(organization_id,id),
  FOREIGN KEY (organization_id,member_id) REFERENCES server_members(organization_id,id),
  FOREIGN KEY (organization_id,event_id) REFERENCES sync_events(organization_id,event_id)
);

CREATE INDEX server_savings_transactions_account_date_idx
  ON server_savings_transactions(organization_id,account_id,occurred_at DESC);
