# UOMS synchronization server

Java 17 / Spring Boot 3.4 API foundation. Build and run from this directory with Gradle 8.11.1.

## Implemented APIs

- `GET /api/v1/bootstrap`: returns the active organization, user, registered device and permitted branch roles. Password hashes and credential secrets are never returned.
- `POST /api/v1/admin/devices`: organization admin provisions a device in PENDING state for an active user.
- `POST /api/v1/admin/devices/{deviceId}/activate`: organization admin activates an approved pending device.
- `POST /api/v1/admin/devices/{deviceId}/revoke`: organization admin revokes a device; ingest/bootstrap checks device status on every request.
- `POST /api/v1/sync/events`: accepts batches of up to 100 schema-v1 event envelopes.
- `GET /api/v1/sync/changes?branchId=<uuid>&afterSequence=<n>&limit=<n>`: branch-authorized, cursor-based event download; page size is capped at 200.
- `GET /api/v1/sync/transfers?branchId=<uuid>`: canonical transfer snapshot for transfers where the authorized branch is source or destination; used to discover incoming transfers and reconcile terminal states.
- OAuth2 JWT resource-server validation is stateless.
- Read endpoints require `SCOPE_sync:read`; event ingest requires `SCOPE_sync:write`; device administration requires `SCOPE_devices:admin` plus an active `ORG_ADMIN` or `SYSTEM_ADMIN` role in the organization.
- Token claims: `organization_id`, `user_id`, `device_id`, and `branch_ids`.
- Event storage uses (organization_id, event_id) idempotency and SHA-256 hashes over canonicalized envelope/payload JSON.
- Versioned event registry rejects unknown, disabled, wrong-aggregate or incomplete event contracts before storage.
- Reusing an event ID with different content is recorded as a conflict.
- Branch transfers have server-side PENDING -> RECEIVED or PENDING -> CANCELLED lifecycle validation. Receipt is destination-branch-only; cancellation is source-branch-only; state transitions are serialized with row locking/conditional updates.
- Transfer initiate/receive/cancel events create immutable, balanced server double-entry journals using system accounts for cash on hand and inter-branch receivable/payable. Each journal is keyed by its event ID.
- Audit records are written for event acceptance and transfer conflicts.
- Flyway runs PostgreSQL migrations from `../database/migrations`, including the base sync schema, server ledger, event schema registry and contract corrections.

## Configuration

Set `DATABASE_URL`, `DATABASE_USER`, `DATABASE_PASSWORD`, and `JWT_ISSUER_URI` in the deployment environment. The external identity provider must issue signed access tokens with the required claims and scopes. After an admin provisions and activates a device, the identity provider must issue a short-lived token for that exact organization/user/device and only the user's permitted branch IDs. The API does not issue passwords, access tokens or refresh tokens. Use TLS, managed signing keys and secret storage in deployment. Never use the sample placeholder issuer or default database password in production.

## Important financial boundary

Most accepted event types are durably stored but still await server-side domain application. The transfer handler applies the canonical transfer lifecycle and posts balanced journals. Savings deposits and withdrawals validate account/branch ownership, lock the account row, enforce business idempotency and withdrawal minimum balance, update server balances and post balanced journals. Loan disbursement validates the approved application and the full installment schedule; repayment locks the loan/installments, validates principal/interest allocations, advance-payment permission, receipt/business idempotency and posts balanced journals. Cash expenses/bank movements, branch cash opening-balance controls, complete configurable chart of accounts and KYC processing remain incomplete. `ACCEPTED` means stored; only `APPLIED` means the server handler completed. Do not use this development server for live customer funds.

Device enrollment/token issuance, external identity-provider integration, automated multi-branch snapshot reconciliation, financial domain handlers, KYC document upload, deployment, backup/restore drills and independent security testing remain release gates.
