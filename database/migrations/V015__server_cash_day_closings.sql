-- Server-side daily cash closing and reconciliation evidence.
CREATE TABLE server_cash_day_closings (
  organization_id UUID NOT NULL REFERENCES organizations(id),
  id UUID NOT NULL,
  branch_id UUID NOT NULL,
  event_id UUID NOT NULL,
  business_date DATE NOT NULL,
  opening_cash_paisa BIGINT NOT NULL CHECK (opening_cash_paisa >= 0),
  expected_closing_paisa BIGINT NOT NULL CHECK (expected_closing_paisa >= 0),
  counted_closing_paisa BIGINT NOT NULL CHECK (counted_closing_paisa >= 0),
  variance_paisa BIGINT NOT NULL,
  notes TEXT,
  occurred_at TIMESTAMPTZ NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  PRIMARY KEY (organization_id,id),
  UNIQUE (organization_id,event_id),
  UNIQUE (organization_id,branch_id,business_date),
  FOREIGN KEY (organization_id,branch_id) REFERENCES branches(organization_id,id),
  FOREIGN KEY (organization_id,event_id) REFERENCES sync_events(organization_id,event_id),
  CHECK (variance_paisa = counted_closing_paisa - expected_closing_paisa)
);

CREATE INDEX server_cash_day_closings_branch_date_idx
  ON server_cash_day_closings(organization_id,branch_id,business_date DESC);
