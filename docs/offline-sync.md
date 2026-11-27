# Offline synchronization contract

## Write path
1. Validate the user's role and form fields locally for immediate feedback.
2. In one Room database transaction, save the local business record and append a UUID-keyed outbox event.
3. Show the record as **Pending sync**; never imply the server has accepted it.
4. WorkManager sends pending events over authenticated TLS when connectivity is available.
5. Server enforces unique (organization_id, idempotency_key) and returns the canonical result.
6. Mark the event synced only after a successful server acknowledgement.

## Retry and conflicts
- Retry transient network/5xx failures with exponential backoff and jitter.
- Do not retry permanent validation/authorization errors forever; surface them to an authorized supervisor.
- A duplicate idempotency key returns the original result, not a second financial posting.
- Never use last-write-wins for posted transactions, approvals, reversals or ledger entries.
- Conflicts are retained with server/local versions and require an auditable resolution.

## Field device controls
- Bind queued events to organization, branch, authenticated user and registered device.
- Encrypt sensitive local data using Android Keystore-backed keys.
- Provide device logout/revocation and a documented lost-device process.
- Do not store plaintext passwords, PINs, full NID values or payment credentials.
- Define local retention and secure deletion rules with the organization's compliance officer.

## Not implemented yet
The first commit contains the local Room foundation and outbox data model only. Worker, API client, login, encryption and server-side idempotency endpoint are follow-up implementation tasks.
