# UOMS synchronization server

Java 17 / Spring Boot 3.4 API foundation. Build and run from this directory with Gradle 8.11.1.

## Implemented in this milestone

- Stateless Spring Security OAuth2 JWT resource-server validation.
- `POST /api/v1/sync/events` accepts batches of up to 100 schema-v1 event envelopes.
- Requires `SCOPE_sync:write` and token claims `organization_id`, `user_id`, `device_id`, and `branch_ids`.
- Enforces organization, device and branch claims against every submitted event.
- Stores events using (organization_id, event_id) idempotency and SHA-256 payload hashes.
- Returns ACCEPTED, DUPLICATE, CONFLICT or REJECTED per event.
- Writes acceptance audit records and records event-ID/payload mismatches as conflicts.
- Flyway runs the initial PostgreSQL migration from `../database/migrations`.

## Configuration

Set `DATABASE_URL`, `DATABASE_USER`, `DATABASE_PASSWORD`, and `JWT_ISSUER_URI` in the deployment environment. The JWT issuer must issue signed access tokens with the required claims and `sync:write` scope. Use TLS, managed signing keys and secret storage in deployment. Never use the sample placeholder issuer or default database password in production.

## Important boundary

The endpoint currently durably accepts and records sync events; it does **not** yet apply financial domain events to the server ledger. ACCEPTED means safely received, not financially posted. Domain handlers, device enrollment/token issuance, bootstrap/download cursor APIs, role-aware command authorization and cross-device transfer processing are subsequent milestones. No live-funds use until those controls and integration/security tests are complete.
