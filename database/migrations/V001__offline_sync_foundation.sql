-- PostgreSQL server foundation for UOMS offline synchronization.
-- Apply with Flyway before enabling any device sync.
CREATE EXTENSION IF NOT EXISTS pgcrypto;

CREATE TABLE organizations (
  id UUID PRIMARY KEY,
  code VARCHAR(40) NOT NULL UNIQUE,
  name_bn VARCHAR(200) NOT NULL,
  name_en VARCHAR(200),
  status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','SUSPENDED','CLOSED')),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE branches (
  id UUID PRIMARY KEY,
  organization_id UUID NOT NULL REFERENCES organizations(id),
  code VARCHAR(40) NOT NULL,
  name_bn VARCHAR(200) NOT NULL,
  name_en VARCHAR(200),
  status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','SUSPENDED','CLOSED')),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (organization_id, id),
  UNIQUE (organization_id, code)
);

CREATE TABLE app_users (
  id UUID PRIMARY KEY,
  organization_id UUID NOT NULL REFERENCES organizations(id),
  username VARCHAR(120) NOT NULL,
  display_name VARCHAR(200) NOT NULL,
  password_hash TEXT NOT NULL,
  status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','DISABLED','LOCKED')),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (organization_id, id),
  UNIQUE (organization_id, username)
);

CREATE TABLE user_branch_roles (
  organization_id UUID NOT NULL,
  user_id UUID NOT NULL,
  branch_id UUID NOT NULL,
  role_code VARCHAR(60) NOT NULL,
  PRIMARY KEY (organization_id, user_id, branch_id, role_code),
  FOREIGN KEY (organization_id, user_id) REFERENCES app_users(organization_id, id),
  FOREIGN KEY (organization_id, branch_id) REFERENCES branches(organization_id, id)
);

CREATE TABLE registered_devices (
  id UUID PRIMARY KEY,
  organization_id UUID NOT NULL REFERENCES organizations(id),
  user_id UUID NOT NULL,
  device_public_key BYTEA,
  token_hash BYTEA,
  status VARCHAR(20) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','ACTIVE','REVOKED')),
  last_seen_at TIMESTAMPTZ,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  FOREIGN KEY (organization_id, user_id) REFERENCES app_users(organization_id, id)
);

-- An event ID is generated once on the device and reused for every retry.
-- The server stores the canonical payload hash to detect key reuse with altered data.
CREATE TABLE sync_events (
  organization_id UUID NOT NULL REFERENCES organizations(id),
  event_id UUID NOT NULL,
  device_id UUID NOT NULL REFERENCES registered_devices(id),
  branch_id UUID NOT NULL,
  aggregate_type VARCHAR(80) NOT NULL,
  aggregate_id UUID NOT NULL,
  event_type VARCHAR(100) NOT NULL,
  schema_version INTEGER NOT NULL CHECK (schema_version > 0),
  payload JSONB NOT NULL,
  payload_sha256 BYTEA NOT NULL,
  client_occurred_at TIMESTAMPTZ NOT NULL,
  server_received_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  server_sequence BIGINT GENERATED ALWAYS AS IDENTITY,
  processing_status VARCHAR(20) NOT NULL DEFAULT 'ACCEPTED'
    CHECK (processing_status IN ('ACCEPTED','APPLIED','CONFLICT','REJECTED')),
  PRIMARY KEY (organization_id, event_id),
  FOREIGN KEY (organization_id, branch_id) REFERENCES branches(organization_id, id)
);
CREATE INDEX sync_events_branch_sequence_idx ON sync_events(organization_id, branch_id, server_sequence);

CREATE TABLE sync_conflicts (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  organization_id UUID NOT NULL REFERENCES organizations(id),
  event_id UUID NOT NULL,
  branch_id UUID NOT NULL,
  conflict_code VARCHAR(80) NOT NULL,
  server_snapshot JSONB,
  client_payload_hash BYTEA NOT NULL,
  status VARCHAR(20) NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN','RESOLVED','DISMISSED')),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  resolved_at TIMESTAMPTZ,
  resolved_by UUID,
  resolution_note TEXT,
  FOREIGN KEY (organization_id, event_id) REFERENCES sync_events(organization_id, event_id),
  FOREIGN KEY (organization_id, branch_id) REFERENCES branches(organization_id, id)
);

CREATE UNIQUE INDEX sync_conflicts_one_open_idx
  ON sync_conflicts(organization_id, event_id, conflict_code) WHERE status = 'OPEN';

CREATE TABLE server_audit_logs (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  organization_id UUID NOT NULL REFERENCES organizations(id),
  branch_id UUID,
  actor_user_id UUID,
  device_id UUID,
  action VARCHAR(100) NOT NULL,
  resource_type VARCHAR(80) NOT NULL,
  resource_id UUID,
  correlation_id UUID,
  details JSONB NOT NULL DEFAULT '{}'::jsonb,
  occurred_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX server_audit_org_time_idx ON server_audit_logs(organization_id, occurred_at DESC);

-- Cross-branch transfers have a single canonical server lifecycle. A receiving
-- branch confirmation is a separate event; neither branch may overwrite status.
CREATE TABLE branch_transfer_sync (
  organization_id UUID NOT NULL REFERENCES organizations(id),
  transfer_id UUID NOT NULL,
  source_branch_id UUID NOT NULL,
  destination_branch_id UUID NOT NULL,
  amount_paisa BIGINT NOT NULL CHECK (amount_paisa > 0),
  description TEXT NOT NULL DEFAULT '',
  status VARCHAR(20) NOT NULL CHECK (status IN ('PENDING','RECEIVED','CANCELLED')),
  created_event_id UUID NOT NULL,
  received_event_id UUID,
  cancelled_event_id UUID,
  created_at TIMESTAMPTZ NOT NULL,
  received_at TIMESTAMPTZ,
  cancelled_at TIMESTAMPTZ,
  PRIMARY KEY (organization_id, transfer_id),
  CHECK (source_branch_id <> destination_branch_id),
  FOREIGN KEY (organization_id, source_branch_id) REFERENCES branches(organization_id, id),
  FOREIGN KEY (organization_id, destination_branch_id) REFERENCES branches(organization_id, id),
  FOREIGN KEY (organization_id, created_event_id) REFERENCES sync_events(organization_id, event_id),
  FOREIGN KEY (organization_id, received_event_id) REFERENCES sync_events(organization_id, event_id),
  FOREIGN KEY (organization_id, cancelled_event_id) REFERENCES sync_events(organization_id, event_id)
);

-- Financial events are immutable. Corrections must be new reversal/adjustment events.
CREATE TABLE financial_integrity_checks (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  organization_id UUID NOT NULL REFERENCES organizations(id),
  branch_id UUID NOT NULL,
  check_type VARCHAR(80) NOT NULL,
  reference_id UUID,
  passed BOOLEAN NOT NULL,
  details JSONB NOT NULL DEFAULT '{}'::jsonb,
  checked_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  FOREIGN KEY (organization_id, branch_id) REFERENCES branches(organization_id, id)
);
