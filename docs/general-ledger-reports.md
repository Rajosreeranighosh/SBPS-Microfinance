# General ledger and date-range financial reports

## Report requirements

All reports use the organization's selected branch scope and Asia/Dhaka business dates. The UI should convert a selected inclusive date range to a half-open timestamp interval: start-of-first-day inclusive through start-of-day-after-last-day exclusive. Balance sheet is an as-of report, not a movement report.

1. **Balance sheet (as of date):** assets, liabilities, equity, and accumulated current/retained surplus. The report must show whether assets equal liabilities plus equity.
2. **Receive / payment:** cash and bank account debit movements are receipts; cash and bank account credit movements are payments. Display account-wise and consolidated totals.
3. **Income / expenses:** date-range totals grouped by income and expense account head, with net surplus/deficit.
4. **Account-head ledger:** selected account head, opening balance before the range, chronologically ordered posted journal lines, debit, credit, running balance, and closing balance.

## Posting model required before production reports

- Maintain a controlled chart of accounts per organization, with stable account codes, parent/child grouping, account class (asset/liability/equity/income/expense), normal side, active state, and cash/bank classification.
- Post immutable journal entries with at least two lines, one positive side per line, equal total debits and credits, organization/branch scope, posting timestamp, source reference, idempotency key, and actor/audit metadata.
- Loan disbursement, loan repayment principal/interest, savings deposit/withdrawal, cash expense/income, bank movement and inter-branch transfer must each post balanced journal entries in the same database transaction as their source transaction and outbox event.
- Reversals must be new balanced entries linked to the original; never edit or delete a posted journal.
- Opening balances must be loaded as a balanced opening journal, not typed independently into each report.
- Report queries must exclude drafts and use posted entries only. Date filtering is start-inclusive/end-exclusive. Organization and branch scope must be enforced in the query, not just the UI.
- Account-head changes, report export/printing, and back-dated postings require permission and audit controls.

## Persistent accounting foundation (schema v13)

Room now stores organization-scoped account heads, posted journal headers and debit/credit lines. Account-head codes are unique within an organization. Journal idempotency keys are unique within an organization. Posting validates active account heads, branch/organization scope, positive single-sided lines, at least two lines, exact debit-credit equality and a matching outbox event. Journal header, lines and outbox event are committed in one Room transaction. Retries with the same key must match the original header and line payload. Date-range DAO flows are branch- and organization-scoped and exclude non-posted entries.

Migration `12 -> 13` creates the three ledger tables and indexes. Existing operational transactions have not yet been migrated or automatically journaled.

## Current implementation status

The new GeneralLedgerReports.kt file contains pure, read-only calculations for date-range account ledger, receive/payment, income/expense, and as-of balance sheet. It validates that each supplied journal entry is balanced and uses integer poisha. Unit tests cover opening/running/closing balances, date filtering, statement totals and rejection of an unbalanced entry.

**Important limitation:** the calculation layer is not yet wired to Compose report screens or to automatic journal creation from loan, savings and cash operations. A persistent chart of accounts and journal now exist, but they are initially empty unless account heads and journal entries are explicitly created. Existing operational cash movements are not sufficient to produce a trustworthy balance sheet. Do not label the current demo data as audited financial statements or use it for live accounting until the persistent journal, transaction-to-journal posting, migrations, UI, reconciliation and institutional accounting policies are implemented and tested.
