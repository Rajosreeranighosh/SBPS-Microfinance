-- UOMS PostgreSQL reference schema (initial migration)
-- Use NUMERIC(19,2) for BDT. Never use FLOAT/DOUBLE for money.
CREATE EXTENSION IF NOT EXISTS pgcrypto;

CREATE TABLE organizations (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  name_bn VARCHAR(200) NOT NULL,
  name_en VARCHAR(200) NOT NULL,
  registration_no VARCHAR(100),
  status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','SUSPENDED','CLOSED')),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE branches (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  organization_id UUID NOT NULL REFERENCES organizations(id),
  code VARCHAR(30) NOT NULL,
  name_bn VARCHAR(200) NOT NULL,
  name_en VARCHAR(200) NOT NULL,
  address TEXT,
  status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
  UNIQUE (organization_id, code),
  UNIQUE (organization_id, id)
);

CREATE TABLE app_users (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  organization_id UUID NOT NULL REFERENCES organizations(id),
  username VARCHAR(120) NOT NULL,
  full_name VARCHAR(200) NOT NULL,
  phone VARCHAR(30),
  password_hash TEXT NOT NULL,
  status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (organization_id, username),
  UNIQUE (organization_id, id)
);

CREATE TABLE roles (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  organization_id UUID NOT NULL REFERENCES organizations(id),
  code VARCHAR(50) NOT NULL,
  name VARCHAR(120) NOT NULL,
  UNIQUE (organization_id, code),
  UNIQUE (organization_id, id)
);

CREATE TABLE user_branch_roles (
  organization_id UUID NOT NULL,
  user_id UUID NOT NULL,
  branch_id UUID NOT NULL,
  role_id UUID NOT NULL,
  PRIMARY KEY (user_id, branch_id, role_id),
  FOREIGN KEY (organization_id, user_id) REFERENCES app_users(organization_id, id),
  FOREIGN KEY (organization_id, branch_id) REFERENCES branches(organization_id, id),
  FOREIGN KEY (organization_id, role_id) REFERENCES roles(organization_id, id)
);

CREATE TABLE members (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  organization_id UUID NOT NULL REFERENCES organizations(id),
  branch_id UUID NOT NULL,
  member_no VARCHAR(50) NOT NULL,
  name_bn VARCHAR(200) NOT NULL,
  name_en VARCHAR(200),
  phone VARCHAR(30),
  national_id_encrypted BYTEA,
  address TEXT,
  status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (organization_id, member_no),
  UNIQUE (organization_id, id),
  FOREIGN KEY (organization_id, branch_id) REFERENCES branches(organization_id, id)
);

CREATE TABLE savings_products (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  organization_id UUID NOT NULL REFERENCES organizations(id),
  code VARCHAR(40) NOT NULL,
  name_bn VARCHAR(150) NOT NULL,
  name_en VARCHAR(150) NOT NULL,
  minimum_balance NUMERIC(19,2) NOT NULL DEFAULT 0 CHECK (minimum_balance >= 0),
  annual_rate NUMERIC(7,4) NOT NULL DEFAULT 0 CHECK (annual_rate >= 0),
  active BOOLEAN NOT NULL DEFAULT TRUE,
  UNIQUE (organization_id, code),
  UNIQUE (organization_id, id)
);

CREATE TABLE savings_accounts (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  organization_id UUID NOT NULL,
  branch_id UUID NOT NULL,
  member_id UUID NOT NULL,
  product_id UUID NOT NULL,
  account_no VARCHAR(50) NOT NULL,
  status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
  opened_at DATE NOT NULL DEFAULT CURRENT_DATE,
  UNIQUE (organization_id, account_no),
  UNIQUE (organization_id, id),
  FOREIGN KEY (organization_id, branch_id) REFERENCES branches(organization_id, id),
  FOREIGN KEY (organization_id, member_id) REFERENCES members(organization_id, id),
  FOREIGN KEY (organization_id, product_id) REFERENCES savings_products(organization_id, id)
);

CREATE TABLE loan_products (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  organization_id UUID NOT NULL REFERENCES organizations(id),
  code VARCHAR(40) NOT NULL,
  name_bn VARCHAR(150) NOT NULL,
  name_en VARCHAR(150) NOT NULL,
  interest_method VARCHAR(20) NOT NULL CHECK (interest_method IN ('FLAT','DECLINING')),
  annual_rate NUMERIC(7,4) NOT NULL CHECK (annual_rate >= 0),
  min_amount NUMERIC(19,2) NOT NULL CHECK (min_amount >= 0),
  max_amount NUMERIC(19,2) NOT NULL CHECK (max_amount >= min_amount),
  default_installments INTEGER NOT NULL CHECK (default_installments > 0),
  frequency VARCHAR(20) NOT NULL CHECK (frequency IN ('DAILY','WEEKLY','MONTHLY')),
  active BOOLEAN NOT NULL DEFAULT TRUE,
  UNIQUE (organization_id, code),
  UNIQUE (organization_id, id)
);

CREATE TABLE loans (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  organization_id UUID NOT NULL,
  branch_id UUID NOT NULL,
  member_id UUID NOT NULL,
  product_id UUID NOT NULL,
  loan_no VARCHAR(50) NOT NULL,
  principal NUMERIC(19,2) NOT NULL CHECK (principal > 0),
  approved_by UUID,
  disbursed_at TIMESTAMPTZ,
  status VARCHAR(24) NOT NULL CHECK (status IN ('APPLIED','APPROVED','REJECTED','DISBURSED','CLOSED','WRITTEN_OFF')),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (organization_id, loan_no),
  UNIQUE (organization_id, id),
  FOREIGN KEY (organization_id, branch_id) REFERENCES branches(organization_id, id),
  FOREIGN KEY (organization_id, member_id) REFERENCES members(organization_id, id),
  FOREIGN KEY (organization_id, product_id) REFERENCES loan_products(organization_id, id),
  FOREIGN KEY (organization_id, approved_by) REFERENCES app_users(organization_id, id)
);

CREATE TABLE loan_installments (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  organization_id UUID NOT NULL,
  loan_id UUID NOT NULL,
  installment_no INTEGER NOT NULL CHECK (installment_no > 0),
  due_date DATE NOT NULL,
  principal_due NUMERIC(19,2) NOT NULL CHECK (principal_due >= 0),
  interest_due NUMERIC(19,2) NOT NULL CHECK (interest_due >= 0),
  status VARCHAR(20) NOT NULL DEFAULT 'DUE',
  UNIQUE (loan_id, installment_no),
  FOREIGN KEY (organization_id, loan_id) REFERENCES loans(organization_id, id)
);

CREATE TABLE financial_transactions (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  organization_id UUID NOT NULL,
  branch_id UUID NOT NULL,
  member_id UUID,
  account_type VARCHAR(20) NOT NULL CHECK (account_type IN ('SAVINGS','LOAN','CASH','EXPENSE','OTHER')),
  transaction_type VARCHAR(40) NOT NULL,
  amount NUMERIC(19,2) NOT NULL CHECK (amount > 0),
  currency CHAR(3) NOT NULL DEFAULT 'BDT',
  idempotency_key UUID NOT NULL,
  device_id VARCHAR(120),
  created_by UUID NOT NULL,
  occurred_at TIMESTAMPTZ NOT NULL,
  received_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
  reversed_transaction_id UUID REFERENCES financial_transactions(id),
  UNIQUE (organization_id, idempotency_key),
  UNIQUE (organization_id, id),
  FOREIGN KEY (organization_id, branch_id) REFERENCES branches(organization_id, id),
  FOREIGN KEY (organization_id, member_id) REFERENCES members(organization_id, id),
  FOREIGN KEY (organization_id, created_by) REFERENCES app_users(organization_id, id)
);

CREATE TABLE chart_of_accounts (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  organization_id UUID NOT NULL REFERENCES organizations(id),
  code VARCHAR(30) NOT NULL,
  name_bn VARCHAR(150) NOT NULL,
  name_en VARCHAR(150) NOT NULL,
  account_class VARCHAR(20) NOT NULL CHECK (account_class IN ('ASSET','LIABILITY','EQUITY','INCOME','EXPENSE')),
  parent_id UUID,
  active BOOLEAN NOT NULL DEFAULT TRUE,
  UNIQUE (organization_id, code),
  UNIQUE (organization_id, id),
  FOREIGN KEY (organization_id, parent_id) REFERENCES chart_of_accounts(organization_id, id)
);

CREATE TABLE journal_entries (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  organization_id UUID NOT NULL,
  branch_id UUID NOT NULL,
  entry_no VARCHAR(50) NOT NULL,
  source_transaction_id UUID,
  description TEXT NOT NULL,
  status VARCHAR(20) NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT','POSTED','REVERSED')),
  posted_by UUID,
  occurred_at TIMESTAMPTZ NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (organization_id, entry_no),
  UNIQUE (organization_id, id),
  FOREIGN KEY (organization_id, branch_id) REFERENCES branches(organization_id, id),
  FOREIGN KEY (organization_id, source_transaction_id) REFERENCES financial_transactions(organization_id, id),
  FOREIGN KEY (organization_id, posted_by) REFERENCES app_users(organization_id, id)
);

CREATE TABLE journal_lines (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  organization_id UUID NOT NULL,
  journal_entry_id UUID NOT NULL,
  account_id UUID NOT NULL,
  debit NUMERIC(19,2) NOT NULL DEFAULT 0 CHECK (debit >= 0),
  credit NUMERIC(19,2) NOT NULL DEFAULT 0 CHECK (credit >= 0),
  CHECK ((debit > 0 AND credit = 0) OR (credit > 0 AND debit = 0)),
  FOREIGN KEY (organization_id, journal_entry_id) REFERENCES journal_entries(organization_id, id),
  FOREIGN KEY (organization_id, account_id) REFERENCES chart_of_accounts(organization_id, id)
);

CREATE TABLE sync_outbox (
  id UUID PRIMARY KEY,
  organization_id UUID NOT NULL REFERENCES organizations(id),
  aggregate_type VARCHAR(60) NOT NULL,
  aggregate_id UUID NOT NULL,
  event_type VARCHAR(80) NOT NULL,
  schema_version INTEGER NOT NULL DEFAULT 1,
  payload JSONB NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  attempts INTEGER NOT NULL DEFAULT 0,
  last_error TEXT,
  synced_at TIMESTAMPTZ
);

CREATE TABLE audit_log (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  organization_id UUID NOT NULL REFERENCES organizations(id),
  branch_id UUID,
  actor_user_id UUID,
  action VARCHAR(80) NOT NULL,
  entity_type VARCHAR(80) NOT NULL,
  entity_id UUID,
  device_id VARCHAR(120),
  details JSONB NOT NULL DEFAULT '{}'::jsonb,
  occurred_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_members_branch ON members(organization_id, branch_id, status);
CREATE INDEX idx_loans_member ON loans(organization_id, member_id, status);
CREATE INDEX idx_installments_due ON loan_installments(organization_id, due_date, status);
CREATE INDEX idx_transactions_occurred ON financial_transactions(organization_id, branch_id, occurred_at);
CREATE INDEX idx_outbox_pending ON sync_outbox(organization_id, created_at) WHERE synced_at IS NULL;
CREATE INDEX idx_audit_entity ON audit_log(organization_id, entity_type, entity_id, occurred_at);
