# Loan lifecycle

## Implemented offline foundation

The Android Room database currently models:

- Loan products with bilingual names, annual nominal rate in basis points, term, repayment frequency, and flat/reducing method selection.
- Applications with requested and approved principal, branch/member/product scope, review status, and timestamps.
- Disbursed loans with principal, outstanding principal, installment amount, term, and lifecycle status.
- Installments with due date, aggregate due/paid amounts, and separate principal/interest due/paid components for schedules created under schema v5. Legacy v4 rows retain NULL component fields because their historical principal/interest split cannot be inferred safely.
- Repayments with an idempotency key and resulting outstanding principal.
- Schema v6 introduces persisted principal/interest allocation rows linked to each repayment and installment. Schema v7 adds a persisted receipt number with an organization-scoped unique index; existing historical repayments are migrated with `LEGACY-` identifiers. Schema v8 adds nullable collecting-field-officer attribution to each repayment, preserving historical rows as unassigned, and indexes officer/date reporting. Schema v9 adds a branch/day cash-closing snapshot with opening cash, loan collections, savings deposits and withdrawals, expected and counted closing cash, variance, and notes. Schema v10 adds offline expense vouchers and bank deposit/withdrawal movements, with organization-scoped idempotency keys and atomic outbox events. Schema v11 adds branch transfer-in/out totals. Schema v12 adds loan-disbursement totals to branch cash closing. Every successful loan disbursement now writes a `LOAN_DISBURSEMENT` branch cash outflow in the same Room transaction as the loan, installments, application status update, and loan outbox event; the movement uses a loan-scoped idempotency key. The Collections screen requires an active field officer for new collections and displays today's totals by recorded collector. The `postAllocatedRepayment` DAO transaction stores allocation rows, installment balances, loan outstanding, repayment and outbox event atomically.
- Outbox events written in the same Room transaction as the local business operation.

The DAO enforces positive amounts, organization/branch/member scope consistency, application review state, approval not exceeding requested principal, and repayment not exceeding the current outstanding balance. Loan balance updates use an optimistic conditional update inside a database transaction.

## Important current limitations

This is a development foundation, not a production microfinance ledger.

- The current UI supports creating products, submitting applications, reviewing applications, locally disbursing approved applications, and a Collections tab that previews and posts allocated repayments through the Room transaction. New collections receive a persisted offline receipt number, and recent receipts are shown in the loan collection screen. The collection flow requires the operator to affirm the institution-approved component order; advance collections are opt-in with a separate approval confirmation. These confirmations are operator acknowledgements, not centrally enforced policy configuration.
- A deterministic flat/reducing interest quote engine now exists, using integer poisha, BigDecimal rate arithmetic, and explicit period-count/periods-per-year inputs. It has unit tests, but its assumptions still require institution approval.
- Weekly/monthly date generation and a factory that maps calculated quotes into Room installment rows now exist. Month-end monthly dates remain anchored to the original first due date.

- A validated disbursement-plan builder combines an APPROVED application with its active, same-organization product and explicit period-count/periods-per-year/first-due-date/time-zone inputs. The Android flow invokes it, previews the approved principal and policy inputs, then persists the loan, generated installments, application state, and outbox event in one Room transaction.
- The legacy `installmentAmountPoisha` field currently stores the first installment's amount as a compatibility value; it must not be interpreted as a fixed amount for variable schedules and should be redesigned in a future migration.
- The Room disbursement DAO now checks approved principal equality, organization/branch scope, sequential installment numbers, and strictly increasing due dates before saving a loan schedule.
- Loan disbursement is reflected as a cash-outflow operational movement, but balanced double-entry journal posting is still not implemented.
- Schema v5 adds nullable principal/interest component fields to installment rows. Newly generated schedules populate all four component balances; migrated legacy rows remain unclassified until reconciled from authoritative records.
- The repayment-allocation planner requires an explicit component-priority policy, allocates due installments first, and includes future installments only when advance payment is explicitly enabled. The Collections tab previews and posts the exact allocation through the Room transaction. The preview timestamp is frozen and reused as the posting timestamp so due-date eligibility cannot change between preview and save.
- Installment allocation and partial-payment allocation are implemented for supported principal/interest splits. Overdue/arrears calculation, penalties, fees, rescheduling, write-offs, and reversals are not implemented.
- The new allocated repayment DAO requires exact allocation of the collected amount to installment principal/interest components. Future-dated installment allocations require explicit advance authorization. Fees, penalties, and unapplied cash are rejected/not supported.
- The daily field-officer summary uses the officer explicitly recorded on each new repayment; legacy records remain unassigned. The daily branch cash close includes loan repayments, loan disbursements, savings deposits/withdrawals, expense vouchers, cash transfers, and bank deposits/withdrawals. It still does not include general income, petty cash, or automatic opening-balance carry-forward. Treat it as a partial operational reconciliation, not a complete cashbook or double-entry accounting journal. No double-entry accounting journal is posted for disbursement or collection.
- Offline outbox events and receipt numbers are persisted, but printable/shareable receipt documents, authenticated server synchronization, server-side idempotency, conflict resolution, and audit review are not yet implemented.
- Local organization and branch IDs are demo constants. They must be replaced with authenticated organization/branch context before production.

## Required implementation order

1. Define and approve the institution's loan calculation policy: flat vs reducing balance, day-count convention, rounding, payment frequency, first due date, grace period, fees, and early/late payment treatment.
2. Implement deterministic schedule calculation with decimal-safe arithmetic and unit tests against approved examples.
3. Implement disbursement with schedule persistence and balanced accounting journal entries.
4. Complete formal approval and centrally enforce component priority, oldest-due ordering, and advance-payment authorization. The local UI currently requires operator acknowledgements, but these are not centrally managed controls. Fees and penalties remain unsupported.
5. Add reversals and correction workflows without editing posted financial records.
6. Add server APIs with authorization, tenant/branch validation, idempotency, immutable audit trail, and reconciliation.
7. Add migration tests, backup/restore tests, offline/online conflict tests, and financial invariant tests.
8. Complete Bangladesh regulatory, tax, privacy, security, and operational review with qualified professionals before any live deployment.

## Financial invariants to test

- Posted amounts are positive integer poisha; never use binary floating point for stored money.
- Sum of schedule components equals the approved total obligation under the approved calculation policy.
- Repayment allocations never exceed the remaining amount due in any component.
- Loan outstanding equals the sum of remaining principal balances.
- Every posted disbursement and repayment has balanced debit and credit journal entries.
- Duplicate event delivery cannot create a second financial posting.
- A correction is represented by a linked reversal and replacement, never by editing a posted transaction.
