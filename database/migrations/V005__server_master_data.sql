-- Server-side master data needed before financial events can be validated.
CREATE TABLE server_centers (
  organization_id UUID NOT NULL REFERENCES organizations(id),
  id UUID NOT NULL,
  branch_id UUID NOT NULL,
  code VARCHAR(60) NOT NULL,
  name_bn VARCHAR(200) NOT NULL,
  name_en VARCHAR(200),
  meeting_day VARCHAR(30),
  status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  PRIMARY KEY (organization_id,id),
  UNIQUE (organization_id,branch_id,code),
  FOREIGN KEY (organization_id,branch_id) REFERENCES branches(organization_id,id)
);

CREATE TABLE server_field_officers (
  organization_id UUID NOT NULL REFERENCES organizations(id),
  id UUID NOT NULL,
  branch_id UUID NOT NULL,
  employee_code VARCHAR(60) NOT NULL,
  name_bn VARCHAR(200) NOT NULL,
  name_en VARCHAR(200),
  phone VARCHAR(40),
  status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  PRIMARY KEY (organization_id,id),
  UNIQUE (organization_id,employee_code),
  FOREIGN KEY (organization_id,branch_id) REFERENCES branches(organization_id,id)
);

CREATE TABLE server_member_groups (
  organization_id UUID NOT NULL REFERENCES organizations(id),
  id UUID NOT NULL,
  branch_id UUID NOT NULL,
  center_id UUID NOT NULL,
  field_officer_id UUID,
  code VARCHAR(60) NOT NULL,
  name_bn VARCHAR(200) NOT NULL,
  name_en VARCHAR(200),
  meeting_day VARCHAR(30),
  status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  PRIMARY KEY (organization_id,id),
  UNIQUE (organization_id,branch_id,code),
  FOREIGN KEY (organization_id,branch_id) REFERENCES branches(organization_id,id),
  FOREIGN KEY (organization_id,center_id) REFERENCES server_centers(organization_id,id),
  FOREIGN KEY (organization_id,field_officer_id) REFERENCES server_field_officers(organization_id,id)
);

CREATE TABLE server_members (
  organization_id UUID NOT NULL REFERENCES organizations(id),
  id UUID NOT NULL,
  branch_id UUID NOT NULL,
  member_number VARCHAR(80) NOT NULL,
  name_bn VARCHAR(200) NOT NULL,
  name_en VARCHAR(200),
  phone VARCHAR(40),
  status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
  group_id UUID,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  PRIMARY KEY (organization_id,id),
  UNIQUE (organization_id,member_number),
  FOREIGN KEY (organization_id,branch_id) REFERENCES branches(organization_id,id),
  FOREIGN KEY (organization_id,group_id) REFERENCES server_member_groups(organization_id,id)
);

CREATE TABLE server_savings_products (
  organization_id UUID NOT NULL REFERENCES organizations(id),
  id UUID NOT NULL,
  code VARCHAR(60) NOT NULL,
  name_bn VARCHAR(200) NOT NULL,
  name_en VARCHAR(200),
  minimum_balance_paisa BIGINT NOT NULL DEFAULT 0 CHECK (minimum_balance_paisa >= 0),
  annual_rate_basis_points INTEGER NOT NULL DEFAULT 0 CHECK (annual_rate_basis_points >= 0),
  status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
  PRIMARY KEY (organization_id,id),
  UNIQUE (organization_id,code)
);

CREATE TABLE server_savings_accounts (
  organization_id UUID NOT NULL REFERENCES organizations(id),
  id UUID NOT NULL,
  branch_id UUID NOT NULL,
  member_id UUID NOT NULL,
  product_id UUID NOT NULL,
  account_number VARCHAR(80) NOT NULL,
  balance_paisa BIGINT NOT NULL DEFAULT 0 CHECK (balance_paisa >= 0),
  status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
  opened_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  PRIMARY KEY (organization_id,id),
  UNIQUE (organization_id,account_number),
  FOREIGN KEY (organization_id,branch_id) REFERENCES branches(organization_id,id),
  FOREIGN KEY (organization_id,member_id) REFERENCES server_members(organization_id,id),
  FOREIGN KEY (organization_id,product_id) REFERENCES server_savings_products(organization_id,id)
);

CREATE TABLE server_loan_products (
  organization_id UUID NOT NULL REFERENCES organizations(id),
  id UUID NOT NULL,
  code VARCHAR(60) NOT NULL,
  name_bn VARCHAR(200),
  name_en VARCHAR(200),
  annual_rate_basis_points INTEGER NOT NULL CHECK (annual_rate_basis_points >= 0),
  term_months INTEGER NOT NULL CHECK (term_months > 0),
  repayment_frequency VARCHAR(30) NOT NULL DEFAULT 'WEEKLY',
  interest_method VARCHAR(30) NOT NULL DEFAULT 'FLAT',
  status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
  PRIMARY KEY (organization_id,id),
  UNIQUE (organization_id,code)
);

CREATE TABLE server_loan_applications (
  organization_id UUID NOT NULL REFERENCES organizations(id),
  id UUID NOT NULL,
  branch_id UUID NOT NULL,
  member_id UUID NOT NULL,
  product_id UUID NOT NULL,
  application_number VARCHAR(80) NOT NULL,
  requested_principal_paisa BIGINT NOT NULL CHECK (requested_principal_paisa > 0),
  requested_term_months INTEGER NOT NULL CHECK (requested_term_months > 0),
  approved_principal_paisa BIGINT CHECK (approved_principal_paisa > 0),
  status VARCHAR(30) NOT NULL DEFAULT 'SUBMITTED',
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  PRIMARY KEY (organization_id,id),
  UNIQUE (organization_id,application_number),
  FOREIGN KEY (organization_id,branch_id) REFERENCES branches(organization_id,id),
  FOREIGN KEY (organization_id,member_id) REFERENCES server_members(organization_id,id),
  FOREIGN KEY (organization_id,product_id) REFERENCES server_loan_products(organization_id,id)
);

CREATE TABLE server_account_heads (
  organization_id UUID NOT NULL REFERENCES organizations(id),
  id UUID NOT NULL,
  code VARCHAR(80) NOT NULL,
  name_bn VARCHAR(200) NOT NULL,
  name_en VARCHAR(200),
  account_class VARCHAR(20) NOT NULL CHECK (account_class IN ('ASSET','LIABILITY','EQUITY','INCOME','EXPENSE')),
  normal_side VARCHAR(10) NOT NULL CHECK (normal_side IN ('DEBIT','CREDIT')),
  is_cash_or_bank BOOLEAN NOT NULL DEFAULT FALSE,
  is_active BOOLEAN NOT NULL DEFAULT TRUE,
  PRIMARY KEY (organization_id,id),
  UNIQUE (organization_id,code)
);
