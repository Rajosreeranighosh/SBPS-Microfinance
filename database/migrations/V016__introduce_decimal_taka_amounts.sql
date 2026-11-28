-- V016: introduce exact decimal Taka shadows without changing legacy readers yet.
-- Legacy integer columns are minor units (poisha): 100 poisha = ৳1.00.
-- Keep legacy columns intact until all server and Android clients use versioned Taka contracts.

ALTER TABLE branch_transfer_sync
  ADD COLUMN amount_taka NUMERIC(19,2);
UPDATE branch_transfer_sync SET amount_taka = amount_paisa::NUMERIC / 100;

ALTER TABLE server_journal_lines
  ADD COLUMN debit_taka NUMERIC(19,2),
  ADD COLUMN credit_taka NUMERIC(19,2);
UPDATE server_journal_lines
SET debit_taka = debit_paisa::NUMERIC / 100,
    credit_taka = credit_paisa::NUMERIC / 100;

ALTER TABLE server_ledger_accounts
  ADD COLUMN balance_taka NUMERIC(19,2);
UPDATE server_ledger_accounts SET balance_taka = balance_paisa::NUMERIC / 100;

ALTER TABLE server_savings_products
  ADD COLUMN minimum_balance_taka NUMERIC(19,2);
UPDATE server_savings_products SET minimum_balance_taka = minimum_balance_paisa::NUMERIC / 100;

ALTER TABLE server_savings_accounts
  ADD COLUMN balance_taka NUMERIC(19,2);
UPDATE server_savings_accounts SET balance_taka = balance_paisa::NUMERIC / 100;

ALTER TABLE server_loan_applications
  ADD COLUMN requested_principal_taka NUMERIC(19,2),
  ADD COLUMN approved_principal_taka NUMERIC(19,2);
UPDATE server_loan_applications
SET requested_principal_taka = requested_principal_paisa::NUMERIC / 100,
    approved_principal_taka = CASE WHEN approved_principal_paisa IS NULL
      THEN NULL ELSE approved_principal_paisa::NUMERIC / 100 END;

ALTER TABLE server_savings_transactions
  ADD COLUMN amount_taka NUMERIC(19,2),
  ADD COLUMN balance_after_taka NUMERIC(19,2);
UPDATE server_savings_transactions
SET amount_taka = amount_paisa::NUMERIC / 100,
    balance_after_taka = balance_after_paisa::NUMERIC / 100;

ALTER TABLE server_loans
  ADD COLUMN principal_taka NUMERIC(19,2),
  ADD COLUMN installment_amount_taka NUMERIC(19,2),
  ADD COLUMN total_interest_taka NUMERIC(19,2),
  ADD COLUMN total_due_taka NUMERIC(19,2),
  ADD COLUMN outstanding_taka NUMERIC(19,2),
  ADD COLUMN principal_outstanding_taka NUMERIC(19,2),
  ADD COLUMN interest_outstanding_taka NUMERIC(19,2);
UPDATE server_loans
SET principal_taka = principal_paisa::NUMERIC / 100,
    installment_amount_taka = installment_amount_paisa::NUMERIC / 100,
    total_interest_taka = total_interest_paisa::NUMERIC / 100,
    total_due_taka = total_due_paisa::NUMERIC / 100,
    outstanding_taka = outstanding_paisa::NUMERIC / 100,
    principal_outstanding_taka = principal_outstanding_paisa::NUMERIC / 100,
    interest_outstanding_taka = interest_outstanding_paisa::NUMERIC / 100;

ALTER TABLE server_loan_installments
  ADD COLUMN due_amount_taka NUMERIC(19,2),
  ADD COLUMN principal_due_taka NUMERIC(19,2),
  ADD COLUMN interest_due_taka NUMERIC(19,2),
  ADD COLUMN principal_paid_taka NUMERIC(19,2),
  ADD COLUMN interest_paid_taka NUMERIC(19,2);
UPDATE server_loan_installments
SET due_amount_taka = due_amount_paisa::NUMERIC / 100,
    principal_due_taka = principal_due_paisa::NUMERIC / 100,
    interest_due_taka = interest_due_paisa::NUMERIC / 100,
    principal_paid_taka = principal_paid_paisa::NUMERIC / 100,
    interest_paid_taka = interest_paid_paisa::NUMERIC / 100;

ALTER TABLE server_loan_repayments
  ADD COLUMN amount_taka NUMERIC(19,2),
  ADD COLUMN outstanding_after_taka NUMERIC(19,2);
UPDATE server_loan_repayments
SET amount_taka = amount_paisa::NUMERIC / 100,
    outstanding_after_taka = outstanding_after_paisa::NUMERIC / 100;

ALTER TABLE server_loan_repayment_allocations
  ADD COLUMN principal_taka NUMERIC(19,2),
  ADD COLUMN interest_taka NUMERIC(19,2);
UPDATE server_loan_repayment_allocations
SET principal_taka = principal_paisa::NUMERIC / 100,
    interest_taka = interest_paisa::NUMERIC / 100;

ALTER TABLE server_branch_cash_openings
  ADD COLUMN opening_amount_taka NUMERIC(19,2);
UPDATE server_branch_cash_openings
SET opening_amount_taka = opening_amount_paisa::NUMERIC / 100;

ALTER TABLE server_cash_movements
  ADD COLUMN amount_taka NUMERIC(19,2);
UPDATE server_cash_movements SET amount_taka = amount_paisa::NUMERIC / 100;

ALTER TABLE server_cash_day_closings
  ADD COLUMN opening_cash_taka NUMERIC(19,2),
  ADD COLUMN expected_closing_taka NUMERIC(19,2),
  ADD COLUMN counted_closing_taka NUMERIC(19,2),
  ADD COLUMN variance_taka NUMERIC(19,2);
UPDATE server_cash_day_closings
SET opening_cash_taka = opening_cash_paisa::NUMERIC / 100,
    expected_closing_taka = expected_closing_paisa::NUMERIC / 100,
    counted_closing_taka = counted_closing_paisa::NUMERIC / 100,
    variance_taka = variance_paisa::NUMERIC / 100;

-- Enforce exact scale and non-negative values where the legacy contract already did so.
ALTER TABLE branch_transfer_sync
  ADD CONSTRAINT branch_transfer_sync_amount_taka_check CHECK (amount_taka > 0);
ALTER TABLE server_journal_lines
  ADD CONSTRAINT server_journal_lines_debit_taka_check CHECK (debit_taka >= 0),
  ADD CONSTRAINT server_journal_lines_credit_taka_check CHECK (credit_taka >= 0),
  ADD CONSTRAINT server_journal_lines_one_sided_taka_check
    CHECK ((debit_taka > 0 AND credit_taka = 0) OR (credit_taka > 0 AND debit_taka = 0));
ALTER TABLE server_ledger_accounts
  ADD CONSTRAINT server_ledger_accounts_balance_taka_check CHECK (balance_taka >= 0);
ALTER TABLE server_savings_products
  ADD CONSTRAINT server_savings_products_minimum_balance_taka_check CHECK (minimum_balance_taka >= 0);
ALTER TABLE server_savings_accounts
  ADD CONSTRAINT server_savings_accounts_balance_taka_check CHECK (balance_taka >= 0);
ALTER TABLE server_loan_applications
  ADD CONSTRAINT server_loan_applications_requested_principal_taka_check CHECK (requested_principal_taka > 0),
  ADD CONSTRAINT server_loan_applications_approved_principal_taka_check
    CHECK (approved_principal_taka IS NULL OR approved_principal_taka > 0);
ALTER TABLE server_savings_transactions
  ADD CONSTRAINT server_savings_transactions_amount_taka_check CHECK (amount_taka > 0),
  ADD CONSTRAINT server_savings_transactions_balance_after_taka_check CHECK (balance_after_taka >= 0);
ALTER TABLE server_loans
  ADD CONSTRAINT server_loans_taka_amounts_check CHECK (
    principal_taka > 0 AND installment_amount_taka > 0 AND total_interest_taka >= 0
    AND total_due_taka >= principal_taka AND outstanding_taka >= 0
    AND principal_outstanding_taka >= 0 AND interest_outstanding_taka >= 0
    AND outstanding_taka = principal_outstanding_taka + interest_outstanding_taka
  );
ALTER TABLE server_loan_installments
  ADD CONSTRAINT server_loan_installments_taka_amounts_check CHECK (
    due_amount_taka > 0 AND principal_due_taka >= 0 AND interest_due_taka >= 0
    AND principal_paid_taka >= 0 AND interest_paid_taka >= 0
  );
ALTER TABLE server_loan_repayments
  ADD CONSTRAINT server_loan_repayments_taka_amounts_check
    CHECK (amount_taka > 0 AND outstanding_after_taka >= 0);
ALTER TABLE server_loan_repayment_allocations
  ADD CONSTRAINT server_loan_repayment_allocations_taka_amounts_check
    CHECK (principal_taka >= 0 AND interest_taka >= 0 AND principal_taka + interest_taka > 0);
ALTER TABLE server_branch_cash_openings
  ADD CONSTRAINT server_branch_cash_openings_amount_taka_check CHECK (opening_amount_taka > 0);
ALTER TABLE server_cash_movements
  ADD CONSTRAINT server_cash_movements_amount_taka_check CHECK (amount_taka > 0);
ALTER TABLE server_cash_day_closings
  ADD CONSTRAINT server_cash_day_closings_taka_amounts_check CHECK (
    opening_cash_taka >= 0 AND expected_closing_taka >= 0 AND counted_closing_taka >= 0
    AND variance_taka = counted_closing_taka - expected_closing_taka
  );

-- Migration verification: every populated legacy monetary value must have a Taka value.
DO $$
DECLARE
  missing_count BIGINT;
BEGIN
  SELECT COUNT(*) INTO missing_count FROM branch_transfer_sync WHERE amount_taka IS NULL;
  IF missing_count <> 0 THEN RAISE EXCEPTION 'V016 branch transfer Taka backfill incomplete'; END IF;
  SELECT COUNT(*) INTO missing_count FROM server_journal_lines WHERE debit_taka IS NULL OR credit_taka IS NULL;
  IF missing_count <> 0 THEN RAISE EXCEPTION 'V016 journal Taka backfill incomplete'; END IF;
  SELECT COUNT(*) INTO missing_count FROM server_ledger_accounts WHERE balance_taka IS NULL;
  IF missing_count <> 0 THEN RAISE EXCEPTION 'V016 ledger account Taka backfill incomplete'; END IF;
  SELECT COUNT(*) INTO missing_count FROM server_savings_products WHERE minimum_balance_taka IS NULL;
  IF missing_count <> 0 THEN RAISE EXCEPTION 'V016 savings product Taka backfill incomplete'; END IF;
  SELECT COUNT(*) INTO missing_count FROM server_savings_accounts WHERE balance_taka IS NULL;
  IF missing_count <> 0 THEN RAISE EXCEPTION 'V016 savings account Taka backfill incomplete'; END IF;
  SELECT COUNT(*) INTO missing_count FROM server_loan_applications
    WHERE requested_principal_taka IS NULL
       OR (approved_principal_paisa IS NOT NULL AND approved_principal_taka IS NULL);
  IF missing_count <> 0 THEN RAISE EXCEPTION 'V016 loan application Taka backfill incomplete'; END IF;
  SELECT COUNT(*) INTO missing_count FROM server_savings_transactions
    WHERE amount_taka IS NULL OR balance_after_taka IS NULL;
  IF missing_count <> 0 THEN RAISE EXCEPTION 'V016 savings transaction Taka backfill incomplete'; END IF;
  SELECT COUNT(*) INTO missing_count FROM server_loans WHERE
    principal_taka IS NULL OR installment_amount_taka IS NULL OR total_interest_taka IS NULL
    OR total_due_taka IS NULL OR outstanding_taka IS NULL
    OR principal_outstanding_taka IS NULL OR interest_outstanding_taka IS NULL;
  IF missing_count <> 0 THEN RAISE EXCEPTION 'V016 loan Taka backfill incomplete'; END IF;
  SELECT COUNT(*) INTO missing_count FROM server_loan_installments WHERE
    due_amount_taka IS NULL OR principal_due_taka IS NULL OR interest_due_taka IS NULL
    OR principal_paid_taka IS NULL OR interest_paid_taka IS NULL;
  IF missing_count <> 0 THEN RAISE EXCEPTION 'V016 installment Taka backfill incomplete'; END IF;
  SELECT COUNT(*) INTO missing_count FROM server_loan_repayments
    WHERE amount_taka IS NULL OR outstanding_after_taka IS NULL;
  IF missing_count <> 0 THEN RAISE EXCEPTION 'V016 repayment Taka backfill incomplete'; END IF;
  SELECT COUNT(*) INTO missing_count FROM server_loan_repayment_allocations
    WHERE principal_taka IS NULL OR interest_taka IS NULL;
  IF missing_count <> 0 THEN RAISE EXCEPTION 'V016 repayment allocation Taka backfill incomplete'; END IF;
  SELECT COUNT(*) INTO missing_count FROM server_branch_cash_openings WHERE opening_amount_taka IS NULL;
  IF missing_count <> 0 THEN RAISE EXCEPTION 'V016 cash opening Taka backfill incomplete'; END IF;
  SELECT COUNT(*) INTO missing_count FROM server_cash_movements WHERE amount_taka IS NULL;
  IF missing_count <> 0 THEN RAISE EXCEPTION 'V016 cash movement Taka backfill incomplete'; END IF;
  SELECT COUNT(*) INTO missing_count FROM server_cash_day_closings WHERE
    opening_cash_taka IS NULL OR expected_closing_taka IS NULL
    OR counted_closing_taka IS NULL OR variance_taka IS NULL;
  IF missing_count <> 0 THEN RAISE EXCEPTION 'V016 cash close Taka backfill incomplete'; END IF;
END $$;
