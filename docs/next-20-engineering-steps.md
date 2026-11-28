# UOMS next 20 engineering steps

This is the execution order for the next UOMS engineering tranche. A step is complete only after its code, migration (if needed), tests and CI evidence are checked. Passing compilation alone does not mean a financial feature is production-ready.

| # | Engineering step | Acceptance condition |
|---:|---|---|
| 1 | Durable Android outbox upload | Stable IDs, secure credentials, bounded WorkManager retry and explicit per-event acknowledgement states |
| 2 | Server authorization and canonical idempotency | Signed claims, active device/membership checks, canonical hashes and mismatch conflicts |
| 3 | Organization/device bootstrap | Safe profile and branch-role response; no password or secret leakage |
| 4 | Cursor-based server download | Branch-scoped paging, monotonic cursors and authorization tests |
| 5 | Android durable download inbox | Room inbox and cursor advance in one transaction; duplicate-safe inserts |
| 6 | Canonical cross-branch transfer lifecycle | Source initiation/cancellation, destination receipt, row locking and conflict audit |
| 7 | Identity-provider and device enrollment | Admin-approved device activation, revocation, short-lived access tokens and refresh rotation |
| 8 | Event schema registry | Typed contracts, compatibility rules, schema upgrades and unknown-event handling |
| 9 | Master-data synchronization | Members, centers, groups, field officers and product definitions with safe conflict handling |
| 10 | Loan application/disbursement handlers | Server validation, immutable schedule, duplicate protection and balanced accounting |
| 11 | Loan repayment processing | Principal/interest allocation validation, advance-payment rules, receipt uniqueness and idempotency |
| 12 | Savings transaction processing | Deposit/withdrawal balance checks, minimum-balance enforcement and duplicate prevention |
| 13 | Cash movement and expense processing | Branch cash/bank movements, expense approval rules and daily close validation |
| 14 | Server double-entry ledger | Immutable journals, account mappings, integer minor units and atomic debit/credit balance checks |
| 15 | Inter-branch accounting | Source/destination receivable/payable postings, cancellation reversals and reconciliation |
| 16 | Download merge/application | Idempotent application of remote changes into Room business tables with conflict inbox |
| 17 | Conflict review and resolution | Bilingual operator UI, audit trail, safe reversal/adjustment workflow and no last-write-wins for money |
| 18 | KYC privacy and document security | Encrypt sensitive identity data, secure document upload, role-based access and retention policy |
| 19 | Integration and resilience testing | Multi-device, multi-branch, duplicate, out-of-order, offline, crash/restart, migration and restore tests |
| 20 | Production operations and release gate | Deployment hardening, monitoring/alerts, backup/restore drills, security review, legal/regulatory review and signed release |

## Current state

Steps 1–9 have implementation in progress or partial coverage. Steps 10–12 now have initial server-side loan disbursement, repayment and savings handlers with balanced journals and focused unit tests; they still need PostgreSQL integration tests, account-balance controls and full reconciliation before they can be treated as production-complete. Cash expenses/bank movements, KYC application, full master-data download/merge and production operations remain open. Continue with integration tests and the remaining handlers rather than treating these steps as finished.

## Non-negotiable accounting rules

- UOMS money is denominated in Bangladeshi Taka (৳), not poisha. Target storage is exact decimal Taka (NUMERIC(19,2) / BigDecimal), never binary floating point.
- Legacy `_paisa` / `Poisha` fields and payloads must be migrated with a versioned, value-preserving database + Android Room + sync-contract migration before live financial data is accepted.
- The server must not silently overwrite financial records.
- An uploaded event is not a posted journal.
- Every financial posting must be atomic, balanced and idempotent.
- Corrections use linked reversals/adjustments, never destructive edits.
- No real customer funds until the production release gate is satisfied.


Steps 10–12 have initial server-side loan disbursement, repayment and savings handlers with balanced journals and focused unit tests; they still need PostgreSQL integration tests, account-balance controls and full reconciliation before they can be treated as production-complete. The branch cash opening foundation (step 14) is in place, and the server now reconstructs account normal-side balances from historical journals (V013), applies debit/credit movements to those balances, and checks branch cash before loan disbursements, source transfers and savings withdrawals. Ledger reductions are guarded against overdrawing the relevant normal-side account, while receipts can restore historical deficits. Server Gradle tests pass on commit 0ddee63; Android CI is still running. The current CI does not execute Flyway migrations against a real PostgreSQL instance, so database integration remains unverified. Daily cash closing now has an initial server handler and V015 audit table: it validates arithmetic, compares submitted opening and expected closing cash with the branch's posted cash-ledger balance at Bangladesh business-day boundaries, records counted cash and variance, and prevents a second close for the same branch/date. It still needs PostgreSQL integration coverage and a dedicated variance approval/reopen workflow. Expense and bank movement handlers, reconciliation, full master-data download/merge, KYC protection and production operations remain open.


## PostgreSQL integration coverage (in progress)

The server CI now provisions PostgreSQL 16 and runs a dedicated integration test that applies the complete Flyway chain (V001–V015) against that database. The test verifies the migration count, critical ledger/cash/sync tables, the JSONB event payload column, and critical branch/date paging indexes. It is deliberately skipped in local unit-test runs unless UOMS_IT_DATABASE_URL is configured. The baseline also includes database-level financial constraint checks. Service-level retry, altered-payload conflict, and batch rollback coverage is now being added; concurrent multi-device posting and end-to-end financial rollback remain required before financial workflows are considered verified.


### PostgreSQL financial constraint tests

The PostgreSQL integration suite now seeds an isolated organization, branch, active device, sync events, ledger accounts and journal entry inside a transaction. It verifies a sample journal's debit/credit totals, confirms PostgreSQL rejects a journal line with both debit and credit populated, and confirms a second cash close for the same branch/business date is rejected. Expected constraint failures are isolated with savepoints and the fixture transaction is rolled back. This exercises database constraints directly; service-level duplicate event delivery, rollback across full financial handlers, and concurrent posting tests remain follow-up work.


### PostgreSQL sync-service integration tests

A service-level integration test now constructs the real `SyncIngestService` over JDBC connected to PostgreSQL 16 and runs it inside real Spring JDBC transactions. It seeds isolated organization, branch, user, role and active-device fixtures. The test verifies that:
- an identical retry of an already-applied member event returns the existing APPLIED state and creates only one server member and one sync-event row;
- reusing the same organization/event ID with changed payload content returns CONFLICT and records one open idempotency-mismatch conflict without overwriting the original member;
- a batch that processes a valid event and then encounters an event outside the token's branch scope rolls back the earlier event and member insert.

The integration test is skipped unless `UOMS_IT_DATABASE_URL` is configured. CI verification is pending for this commit. Concurrent financial posting and rollback tests for journal-producing handlers remain open.


### Concurrent duplicate-delivery coverage

The PostgreSQL sync-service integration suite now also starts two independent JDBC transactions behind a barrier and submits the same event concurrently. It asserts that both callers receive the applied acknowledgement while PostgreSQL retains exactly one sync-event row and one member row. This exercises the unique event key and `INSERT ... ON CONFLICT` idempotency path under contention. It is not a substitute for concurrent distinct financial postings, which still need dedicated journal-level tests. CI for this addition is pending.

### Concurrent financial posting coverage

The PostgreSQL sync-service integration suite now submits two distinct 7,000-poisha branch-expense events concurrently against a seeded 10,000-poisha cash balance. The acceptance criteria are exactly one APPLIED result and one insufficient-cash CONFLICT, a remaining cash balance of 3,000 poisha, one cash-movement record, and a 7,000/7,000 debit-credit journal. This specifically exercises the row lock acquired by the cash-balance check and verifies that concurrent expense posting cannot overdraw branch cash. PostgreSQL CI verification is pending.

### Concurrent loan repayment coverage

Added a PostgreSQL integration scenario with two distinct 7,000-poisha repayments submitted concurrently against the same 10,000-poisha principal installment. The expected result is one APPLIED and one CONFLICT, 3,000 poisha remaining on both the loan and installment, one repayment/allocation, and a single 7,000-poisha balanced repayment journal. The test also checks the cash and loan-principal ledger account balances after posting. CI verification is pending.


### Currency contract correction — Taka (৳)

The product owner explicitly confirmed that all UOMS amounts must be in Bangladeshi Taka, not poisha. The architecture contract is now Taka-denominated with exact two-decimal precision. Inspection found the current implementation still uses legacy integer poisha fields (for example, `balance_paisa`, `principal_paisa`) and sync payload names (for example, `amountPoisha`, `principalPoisha`). These must not be relabelled or interpreted as Taka. A dedicated versioned migration is required across PostgreSQL, server calculations, Android Room data/migrations, and sync event schema versions. It must preserve every historical monetary value exactly and include regression tests for loan schedules, repayment allocation, cash, savings, journal balancing and reports. This migration is now a blocking priority ahead of further financial feature expansion; no live financial data should be accepted until it is complete and verified.
