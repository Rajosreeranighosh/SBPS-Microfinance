CREATE TABLE server_loans (
  organization_id UUID NOT NULL REFERENCES organizations(id),
  id UUID NOT NULL,
  branch_id UUID NOT NULL,
  member_id UUID NOT NULL,
  product_id UUID NOT NULL,
  application_id UUID NOT NULL,
  disbursement_event_id UUID NOT NULL,
  loan_number VARCHAR(80) NOT NULL,
  principal_paisa BIGINT NOT NULL CHECK (principal_paisa > 0),
  installment_amount_paisa BIGINT NOT NULL CHECK (installment_amount_paisa > 0),
  total_interest_paisa BIGINT NOT NULL CHECK (total_interest_paisa >= 0),
  total_due_paisa BIGINT NOT NULL CHECK (total_due_paisa >= principal_paisa),
  outstanding_paisa BIGINT NOT NULL CHECK (outstanding_paisa >= 0),
  status VARCHAR(20) NOT NULL DEFAULT 'DISBURSED' CHECK (status IN ('DISBURSED','CLOSED')),
  disbursed_at TIMESTAMPTZ NOT NULL,
  PRIMARY KEY (organization_id,id),
  UNIQUE (organization_id,loan_number),
  UNIQUE (organization_id,application_id),
  UNIQUE (organization_id,disbursement_event_id),
  FOREIGN KEY (organization_id,branch_id) REFERENCES branches(organization_id,id),
  FOREIGN KEY (organization_id,member_id) REFERENCES server_members(organization_id,id),
  FOREIGN KEY (organization_id,product_id) REFERENCES server_loan_products(organization_id,id),
  FOREIGN KEY (organization_id,application_id) REFERENCES server_loan_applications(organization_id,id),
  FOREIGN KEY (organization_id,disbursement_event_id) REFERENCES sync_events(organization_id,event_id)
);

CREATE TABLE server_loan_installments (
  organization_id UUID NOT NULL REFERENCES organizations(id),
  id UUID NOT NULL,
  branch_id UUID NOT NULL,
  loan_id UUID NOT NULL,
  installment_number INTEGER NOT NULL CHECK (installment_number > 0),
  due_at TIMESTAMPTZ NOT NULL,
  due_amount_paisa BIGINT NOT NULL CHECK (due_amount_paisa > 0),
  principal_due_paisa BIGINT NOT NULL CHECK (principal_due_paisa >= 0),
  interest_due_paisa BIGINT NOT NULL CHECK (interest_due_paisa >= 0),
  principal_paid_paisa BIGINT NOT NULL DEFAULT 0 CHECK (principal_paid_paisa >= 0),
  interest_paid_paisa BIGINT NOT NULL DEFAULT 0 CHECK (interest_paid_paisa >= 0),
  status VARCHAR(20) NOT NULL DEFAULT 'DUE' CHECK (status IN ('DUE','PARTIAL','PAID')),
  PRIMARY KEY (organization_id,id),
  UNIQUE (organization_id,loan_id,installment_number),
  FOREIGN KEY (organization_id,branch_id) REFERENCES branches(organization_id,id),
  FOREIGN KEY (organization_id,loan_id) REFERENCES server_loans(organization_id,id)
);

CREATE TABLE server_loan_repayments (
  organization_id UUID NOT NULL REFERENCES organizations(id),
  id UUID NOT NULL,
  branch_id UUID NOT NULL,
  loan_id UUID NOT NULL,
  member_id UUID NOT NULL,
  event_id UUID NOT NULL,
  receipt_number VARCHAR(80) NOT NULL,
  amount_paisa BIGINT NOT NULL CHECK (amount_paisa > 0),
  outstanding_after_paisa BIGINT NOT NULL CHECK (outstanding_after_paisa >= 0),
  idempotency_key VARCHAR(120) NOT NULL,
  occurred_at TIMESTAMPTZ NOT NULL,
  PRIMARY KEY (organization_id,id),
  UNIQUE (organization_id,receipt_number),
  UNIQUE (organization_id,idempotency_key),
  UNIQUE (organization_id,event_id),
  FOREIGN KEY (organization_id,branch_id) REFERENCES branches(organization_id,id),
  FOREIGN KEY (organization_id,loan_id) REFERENCES server_loans(organization_id,id),
  FOREIGN KEY (organization_id,member_id) REFERENCES server_members(organization_id,id),
  FOREIGN KEY (organization_id,event_id) REFERENCES sync_events(organization_id,event_id)
);

CREATE TABLE server_loan_repayment_allocations (
  organization_id UUID NOT NULL REFERENCES organizations(id),
  id UUID NOT NULL DEFAULT gen_random_uuid(),
  repayment_id UUID NOT NULL,
  loan_id UUID NOT NULL,
  installment_id UUID NOT NULL,
  installment_number INTEGER NOT NULL,
  principal_paisa BIGINT NOT NULL CHECK (principal_paisa >= 0),
  interest_paisa BIGINT NOT NULL CHECK (interest_paisa >= 0),
  CHECK (principal_paisa + interest_paisa > 0),
  PRIMARY KEY (organization_id,id),
  FOREIGN KEY (organization_id,repayment_id) REFERENCES server_loan_repayments(organization_id,id),
  FOREIGN KEY (organization_id,loan_id) REFERENCES server_loans(organization_id,id),
  FOREIGN KEY (organization_id,installment_id) REFERENCES server_loan_installments(organization_id,id)
);

CREATE INDEX server_loans_branch_status_idx
  ON server_loans(organization_id,branch_id,status);
CREATE INDEX server_loan_installments_due_idx
  ON server_loan_installments(organization_id,branch_id,due_at,status);
CREATE INDEX server_loan_repayments_loan_date_idx
  ON server_loan_repayments(organization_id,loan_id,occurred_at DESC);
