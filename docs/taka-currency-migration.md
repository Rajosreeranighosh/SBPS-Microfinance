# UOMS Taka (৳) currency migration plan

## Decision

The canonical UOMS monetary unit is Bangladeshi Taka (৳), stored and exchanged as exact decimal Taka with two fractional digits. Use PostgreSQL `NUMERIC(19,2)` and Java `BigDecimal`; do not use binary floating point or integer poisha as the canonical representation.

A value such as legacy `7000` in a `*_paisa` field represents **৳70.00**, not ৳7,000. Never rename a legacy field or payload without converting its value.

## Repository inventory (2026-11-28)

### PostgreSQL/server

- Flyway migrations now include V016 (decimal Taka shadow columns) and V017 (legacy-write compatibility triggers).
- V010 defines loan principal, installment, repayment and allocation amounts using `*_paisa BIGINT`.
- V014 defines cash movement `amount_paisa BIGINT`.
- V002 and later ledger schema use `debit_paisa` / `credit_paisa` and related balance fields.
- `SyncIngestService` reads `amountPoisha`, `principalPoisha`, and `interestPoisha`, then posts integer values to legacy columns.
- Cash, savings, loan application, loan product, loan schedule and daily cash close handlers also require a complete amount-field audit before schema conversion.

### Android/Room

- `LocalDatabase.kt` includes monetary properties with legacy names such as `monthlyIncomePoisha`, `minimumBalancePoisha`, `balancePoisha`, `amountPoisha`, and `balanceAfterPoisha`.
- These properties are persisted in Room and are serialized into offline outbox payloads. Room migration must preserve all existing records and queued events.
- Audit every Kotlin source and Room migration for `Poisha`, `paisa`, integer arithmetic, report aggregation and formatting before changing entity types.

### Sync compatibility

- Existing event schema contracts and queued offline events use legacy integer-minor-unit names. Do not silently interpret those values as Taka.
- Introduce explicit Taka-denominated event schema versions and server handlers.
- Keep old schema versions available only for controlled migration/compatibility; reject ambiguous payloads. Devices must not upload new financial events until they advertise and use the Taka contract.
- Existing pending outbox events must be migrated transactionally with the same value-preserving conversion, or held for explicit compatibility conversion; never multiply or divide twice on retries.

## Required migration sequence

1. Complete a source and schema inventory of every monetary column, payload field, Room entity, calculation, receipt and report.
2. V016 adds decimal Taka shadow columns and backfills each legacy integer value by dividing by 100 exactly. V017 installs database triggers that keep every shadow value synchronized on legacy inserts and updates. During this phase, legacy poisha columns remain authoritative; do not allow new Taka-contract writers yet. Verify populated-data conversion, row counts, constraints, indexes and foreign keys before retiring old columns.
3. Update server domain/service calculations to `BigDecimal` with explicit scale 2 and rounding rules. Use decimal SQL arithmetic and compare totals exactly.
4. Version financial sync contracts. New payload fields must be explicitly Taka-denominated (for example `amountTaka` and allocation `principalTaka` / `interestTaka` as decimal strings); reject old/new field mixing.
5. Add Room migration(s) that convert persisted monetary values and pending outbox payloads atomically. Update entity properties, calculators, DAOs and UI formatters.
6. Add regression tests for loan schedule generation, partial/full/advance repayment allocation, savings, cash movements, ledger balance, balance sheet, receipts/payments and income/expense reports.
7. Test migration with populated legacy PostgreSQL and Room fixtures, including interrupted migration/reopen, idempotent sync retry and offline queued events.
8. Remove legacy fields only after all supported clients are upgraded and migration evidence is complete.

## Compatibility phase (V017)\n\n- Every mapped legacy `*_paisa` write updates its matching `*_taka` value in the same database statement, including multi-column loan, journal and cash-close records.\n- SQL `NULL` legacy values remain `NULL` in the shadow field (for example, an unapproved loan principal).\n- The trigger intentionally treats legacy poisha as authoritative. Direct writes to Taka shadow columns are not a supported server contract until the server and event schemas are upgraded together.\n- Keep this compatibility layer until all old writers are retired; then make Taka columns authoritative and enforce appropriate `NOT NULL` constraints.\n\n## Financial safety gates

- Exact conversion: legacy integer 12345 becomes Taka 123.45.
- No data loss, double conversion, binary floating point or implicit unit inference.
- Debit and credit totals remain equal to two decimal places.
- Outstanding loan, installment, savings, cash and account balances reconcile before and after migration.
- Existing event IDs and idempotency keys remain stable.
- Do not accept live customer financial events until server, Room and sync-contract migrations all pass.
- CI must run PostgreSQL migration tests and Android Room migration tests against populated legacy fixtures.
