# Architecture

## Scope
UOMS is a microfinance operations platform for organizations with multiple branches, staff roles, members, savings accounts, loan products, loans, collections, cash management and double-entry accounting. This release is the foundation; it does not claim production readiness or regulatory approval.

## Logical architecture
```
Android (Kotlin / Compose)
  UI -> ViewModels -> Use cases -> Repositories
                         |             |
                    Room/SQLite    Sync outbox
                                      |
                              WorkManager worker
                                      |
                         HTTPS REST API (planned)
                                      |
                       Spring Boot service (planned)
                                      |
                            PostgreSQL (planned)
```

## Android layers
- Presentation: Jetpack Compose screens; Bengali/English resource selection.
- Domain: use cases and money/ledger invariants, independent of Android.
- Data: Room entities/DAOs, repositories and a durable outbox.
- Sync: WorkManager retries with exponential backoff; server idempotency keys; cursor-based pull; conflict records for review.

## Core modules
1. Organization, branches, users, roles and permissions
2. Member onboarding, KYC metadata and document references
3. Savings products, accounts, deposits and withdrawals
4. Loan products, applications, approvals, disbursements and schedules
5. Repayments, collection batches, receipts and reversals
6. Cashbook, chart of accounts, journal entries and general ledger
7. Expenses, bank accounts and reconciliation
8. Staff attendance, payroll, inventory and reports (later phases)
9. Audit trail, notifications and data export

## Financial invariants
- UOMS monetary amounts are denominated and entered in Bangladeshi Taka (BDT / ৳), not poisha.
- Persist Taka values with exact decimal arithmetic (PostgreSQL NUMERIC(19,2), Java BigDecimal, and an equivalent exact Android representation); never use binary floating point for money.
- API event contracts, receipts, reports, statements, and user interfaces express amounts in Taka. Do not expose poisha-named amount fields in new contracts.
- A journal entry must balance exactly: total debits = total credits, enforced in the domain and database transaction.
- Persist posted financial events as immutable records. Corrections use linked reversal entries, not edits/deletes.
- Every mutation has a UUID idempotency key and actor, organization, branch and device metadata.
- No client may approve its own transaction where maker-checker policy applies.
- Loan schedules must explicitly define rounding and day-count policy; do not silently alter installment amounts.

### Currency migration gate
The existing database and parts of the Android/server code still contain legacy integer fields and payload names ending in `_paisa` or `Poisha`. These are legacy implementation details, not the target UOMS currency contract. Before accepting live financial data, a versioned migration must convert stored values to Taka decimals, update all server queries and Android Room schemas/migrations, version the sync event payload contracts, and prove that historical balances, repayments, journals and reports retain their exact monetary value. Do not mix legacy and Taka amounts in one calculation or silently reinterpret existing records.

## Offline-first rules
- Reads use Room as the source for the UI.
- New field activity is written locally and added to a durable outbox in the same SQLite transaction.
- Each event has a stable UUID, aggregate ID, created timestamp and schema version.
- Sync is at-least-once; the server deduplicates by organization + idempotency key.
- Server-assigned sequence/cursor is used for pull synchronization.
- Conflicting approvals, reversals, member identity changes and ledger postings are never silently last-write-wins; they enter a review queue.
- Display pending/synced/failed status and last successful sync time.
- Lost devices can be revoked; locally cached sensitive data must be encrypted and removable by policy.

## Security baseline
- TLS for all network traffic; no secrets or private keys in the app.
- Android Keystore-backed encryption for sensitive local fields and tokens.
- Role-based access control enforced on the server, not only in UI.
- Device registration, session expiry, remote revocation and audit logs.
- Minimize KYC data; store documents in controlled object storage, not public URLs.
- Backups encrypted, access-controlled and restore-tested.
- Threat model, penetration test and independent accounting review required before production.

## Delivery milestones
1. Foundation: project structure, schema, bilingual dashboard, offline database setup.
2. Identity: login, device registration, organization/branch and role permissions.
3. Members: onboarding, search, KYC workflow and consent.
4. Savings: product configuration, account opening, deposit/withdrawal and receipts.
5. Loans: application, approval, disbursement, schedules and repayment.
6. Accounting: chart of accounts, journal posting, trial balance and statements.
7. Sync/API: server idempotency, reconciliation, conflict review, monitoring.
8. Pilot: data migration, UAT, security review, backup/restore and controlled rollout.

## Regulatory note
Before deployment in Bangladesh, validate workflows, reporting, record retention and licensing obligations with qualified MFI compliance/accounting professionals and current MRA/Bangladesh Bank requirements as applicable.
