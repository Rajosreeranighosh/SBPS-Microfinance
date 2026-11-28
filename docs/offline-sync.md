# UOMS offline synchronization design

## Delivery boundary
Android remains local-first. A successful local Room transaction and its outbox insert are one atomic operation. A network timeout never rolls back a locally accepted collection, deposit, expense or transfer. The same immutable event UUID is retried until the server returns a durable acknowledgement.

The server is authoritative for identity, organization/branch membership, authorization, global uniqueness, transfer lifecycle and cross-device reconciliation. A device is authoritative only for its locally captured, not-yet-acknowledged work.

## Event envelope (API v1)
```json
{
  "eventId": "UUID generated once on device",
  "deviceId": "registered device UUID",
  "organizationId": "UUID",
  "branchId": "UUID",
  "aggregateType": "LOAN_REPAYMENT",
  "aggregateId": "UUID",
  "eventType": "LOAN_REPAYMENT_RECORDED",
  "schemaVersion": 1,
  "occurredAt": "2026-01-01T10:00:00Z",
  "payload": {}
}
```
Never send passwords, access tokens, full NID, KYC document bytes or unmasked identity values in an event. KYC document content needs a separate encrypted upload protocol and per-role access checks.

## Idempotency and conflict policy
- Primary idempotency key: (organization_id, event_id). A repeated event with the same canonical payload hash receives the original acknowledgement and is not applied twice.
- Reusing an event ID with a different payload hash is rejected and recorded as a security/integrity conflict (HTTP 409).
- Every financial event must also retain its domain idempotency key/receipt identifier. Event-level idempotency does not replace repayment, savings, cash-movement or journal uniqueness.
- Events are append-only. Never last-write-wins merge balances, journal lines, receipts, repayments or transfer states.
- Non-financial profile edits may use optimistic version checks and a reviewable conflict queue.
- Financial corrections are new, linked reversal/adjustment events. Never mutate a posted event to resolve a conflict.

## Device authentication and authorization
Use TLS only. Register devices through an administrator-approved enrollment flow. Issue short-lived signed access tokens with organization, user, device, allowed branch IDs, role/scope and expiry claims. Store refresh credentials in Android Keystore-backed encrypted storage; support remote device revocation and token rotation. Never trust organizationId/branchId from request JSON without comparing them to signed claims and server membership.

The server must enforce organization isolation on every query and write, branch-level access on every branch resource, role/scope checks on sensitive actions, and rate limits on authentication and sync endpoints. Signing keys and database credentials must be supplied through deployment secrets, never committed.

## Retry and recovery
1. Read pending outbox rows in stable creation order.
2. Send a bounded batch with the same event IDs on every retry.
3. Server responds per event: accepted/applied, duplicate, retryable or conflict.
4. Mark only acknowledged/duplicate rows synced. Keep retryable rows pending with exponential backoff and jitter.
5. Persist conflict responses for operator review; never discard or auto-rewrite payloads.
6. Download server changes using a branch cursor into the durable Room inbox; store each page and advance the cursor in one local database transaction. Domain-specific merge/application remains a separate step.
7. On reinstall/device replacement, re-enroll the device and perform a server snapshot plus cursor-based catch-up. Never restore another device's credentials.

## Branch transfer synchronization
A transfer has one UUID across devices and one canonical server lifecycle: PENDING -> RECEIVED or PENDING -> CANCELLED. Source branch creates it; destination branch confirms receipt; only source branch may cancel while pending. The server serializes competing receive/cancel commands in a database transaction and rejects illegal transitions. Source and destination accounting movements are separately recorded and reconciled; no device may manufacture a RECEIVED state by editing a local row.

## Server audit and financial integrity
Persist actor, device, organization, branch, event ID, action, resource, server timestamp and correlation ID. Audit records are append-only. Validate amount > 0, organization/branch ownership, receipt uniqueness, balanced journal debits/credits, allowed account classes and transfer source/destination consistency before applying financial events. Alert on hash mismatch, duplicate business idempotency key with changed content, negative/invalid balances, missing transfer counterpart and unbalanced journal batches.

## Current API and client implementation
- Android uses WorkManager for network-constrained upload and cursor download, HTTPS-only endpoint configuration, Android Keystore AES-GCM credential encryption, bounded batches, stable event IDs and persistent per-event status. Credential replacement resumes only `AUTH_REQUIRED` events belonging to the configured organization, and queues the next sync only after credentials are saved and recovery completes.
- Android treats HTTP 401 as an expired/invalid access-token condition and parks affected outbox events in `AUTH_REQUIRED`; HTTP 403 is a permanent authorization/branch-scope failure and is surfaced as `REJECTED`, not mislabeled as token expiry. Automatic refresh remains disabled until a real identity provider supplies a token endpoint, client registration and refresh-token policy. Pull-only 401/403 responses now stop the current worker run instead of entering an endless transient retry loop; acknowledged uploads remain `UPLOADED` if a later pull is blocked.
- Server exposes authenticated bootstrap, event ingest and branch-scoped cursor download endpoints. Read and write scopes are separate.
- Android Room v20 stores downloaded server events in an inbox and persists a cursor per branch. The inbox is durable staging; it does not yet merge every aggregate into the business tables.
- Android Room v21 persists the latest sync state per organization and branch (`SYNCING`, `SYNCED`, `QUEUED`, `AUTH_REQUIRED`, `FORBIDDEN`, `NETWORK_ERROR` or `ERROR`). Sync Settings displays this state in Bengali and English, including pull-only authorization failures that have no outbox event to annotate. Status records contain no access-token material; disconnecting clears the selected branch status.
- Server transfer handler enforces source-only initiation/cancellation and destination-only receipt, posts balanced immutable source/destination/reversal journals, and exposes a canonical transfer snapshot so destination devices can discover incoming transfers and branches can reconcile terminal states. Missing or premature counterpart events become auditable conflicts.
- Savings deposits and withdrawals are server-applied with locked account balances, unique business idempotency keys, minimum-balance checks for withdrawals, and double-entry cash/savings-liability journals.
- Loan disbursement events include the complete installment schedule; the server reconciles principal/interest totals against the approved application before posting the principal journal.
- Repayment events include installment-level principal/interest allocations; the server locks loan and installment rows, checks outstanding components, future-installment advance permission and receipt/idempotency keys, then posts a balanced cash/principal/interest journal.
- Most other event families are currently stored but not yet applied to a server financial ledger. The UI therefore distinguishes uploaded from server-applied events.

## Initial database foundation
`database/migrations/V001__offline_sync_foundation.sql` defines organization/branch/user membership, device enrollment, idempotent event storage, conflict records, immutable audit records, canonical branch-transfer lifecycle and financial integrity-check results. This is a schema foundation, not a deployed server or a completed authentication system.

## Delivery sequence
1. PostgreSQL schema and API contract (initial foundation).
2. Spring Boot API: JWT resource server, organization/branch bootstrap, batch event ingest and cursor download. Device enrollment and token issuance still require an external identity-provider/admin provisioning flow.
3. Android HTTP client + WorkManager worker, durable backoff, acknowledgements, credential recovery and durable download inbox.
4. Server-side domain handlers for repayments, savings, cash movements, journals and transfers.
5. Cross-device integration tests, migration/restore tests, threat model, penetration testing and operational monitoring.

## Production gate
Do not use this development build for live customer funds until server authentication, authorization, backups, restore drills, financial reconciliation, audit retention, privacy controls, regulatory/legal review and independent security testing are complete.
