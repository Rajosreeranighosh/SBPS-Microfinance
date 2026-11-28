-- Idempotent server record for branch expenses and bank movements.
CREATE TABLE server_cash_movements (
  organization_id UUID NOT NULL REFERENCES organizations(id),
  id UUID NOT NULL,
  branch_id UUID NOT NULL,
  event_id UUID NOT NULL,
  movement_type VARCHAR(30) NOT NULL CHECK (movement_type IN ('EXPENSE','BANK_DEPOSIT','BANK_WITHDRAWAL')),
  amount_paisa BIGINT NOT NULL CHECK (amount_paisa > 0),
  description TEXT NOT NULL,
  counterparty VARCHAR(200),
  reference_number VARCHAR(120),
  idempotency_key VARCHAR(160) NOT NULL,
  occurred_at TIMESTAMPTZ NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  PRIMARY KEY (organization_id,id),
  UNIQUE (organization_id,idempotency_key),
  UNIQUE (organization_id,event_id),
  FOREIGN KEY (organization_id,branch_id) REFERENCES branches(organization_id,id),
  FOREIGN KEY (organization_id,event_id) REFERENCES sync_events(organization_id,event_id)
);

CREATE INDEX server_cash_movements_branch_date_idx
  ON server_cash_movements(organization_id,branch_id,occurred_at,id);
