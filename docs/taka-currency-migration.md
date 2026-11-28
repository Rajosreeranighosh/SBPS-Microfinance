# UOMS currency handling: poisha storage, Taka display

## Approved decision

UOMS keeps **integer poisha as the authoritative internal unit** for the database, accounting calculations, offline records and sync events.

- 100 poisha = ৳1.00
- 500 poisha = ৳5.00
- 1,000 poisha = ৳10.00
- 12,345 poisha = ৳123.45

The app displays Bangladeshi Taka (৳) with exactly two decimal places. Users enter amounts in Taka; the app converts the entered decimal amount to integer poisha using exact decimal arithmetic and rejects values with more than two fractional digits. Never use binary floating point for money.

## Implementation rules

1. Keep existing `*_paisa` / `*Poisha` database columns, Room properties and sync payload fields as the source of truth.
2. Perform loan, installment, savings, collection, transfer, cash, ledger and report calculations using integer poisha. Check for overflow when adding or multiplying.
3. Convert only at the UI boundary:
   - Display: integer poisha / 100, formatted as `৳#,##0.00`.
   - Input: parse a decimal Taka string exactly, multiply by 100, and require an exact integer result.
4. Receipts, statements, balance sheets, receive-payment reports, income-expense reports and account-head ledgers must show Taka, never raw poisha.
5. API and offline outbox retries must preserve the integer poisha value and event ID. Do not reinterpret a legacy poisha payload as Taka.
6. Add tests for 0, 1, 99, 100, 101, 12345 poisha, large values, invalid precision, negative amounts where prohibited, overflow, and round-trip input/display.

## V016/V017 database additions

V016 and V017 have been added to the repository and CI-tested. They introduce decimal Taka shadow columns and triggers that mirror legacy poisha writes into those columns. **These shadow columns are not authoritative and must not be used by application accounting, sync ingestion, or reporting.** The legacy poisha columns remain the source of truth.

Do not proceed with a decimal-Taka database cutover, Room poisha-to-Taka migration, or Taka-denominated sync contract unless the product owner explicitly changes this decision. If shadow columns are retained, treat them as derived compatibility/display data only.

## Financial safety gates

- 100 poisha must always display as ৳1.00, and 12,345 poisha as ৳123.45.
- No double conversion, rounding loss or mixed-unit arithmetic.
- Debits and credits must balance in the same integer unit.
- Loan outstanding, installment allocations, savings, cash and ledger balances must reconcile.
- Offline queued events and idempotency keys must remain unchanged.
- CI must cover conversion helpers, populated Room/PostgreSQL fixtures and financial regression tests.
