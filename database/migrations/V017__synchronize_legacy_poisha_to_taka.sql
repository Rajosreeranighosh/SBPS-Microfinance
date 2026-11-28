-- V017: keep decimal Taka shadow columns synchronized while legacy writers remain active.
-- During this compatibility phase, legacy integer poisha columns remain authoritative.
-- New Taka-contract writers must not be enabled until the server cutover is deployed.

CREATE OR REPLACE FUNCTION sync_legacy_poisha_to_taka()
RETURNS trigger
LANGUAGE plpgsql
AS $$
DECLARE
  i integer;
  legacy_column text;
  taka_column text;
  legacy_value text;
  updated_record jsonb;
BEGIN
  updated_record := to_jsonb(NEW);
  IF TG_NARGS = 0 OR TG_NARGS % 2 <> 0 THEN
    RAISE EXCEPTION 'sync_legacy_poisha_to_taka requires legacy/Taka column pairs';
  END IF;

  i := 0;
  WHILE i < TG_NARGS LOOP
    legacy_column := TG_ARGV[i];
    taka_column := TG_ARGV[i + 1];
    legacy_value := updated_record ->> legacy_column;

    IF legacy_value IS NULL THEN
      updated_record := jsonb_set(updated_record, ARRAY[taka_column], 'null'::jsonb, true);
    ELSE
      updated_record := jsonb_set(
        updated_record,
        ARRAY[taka_column],
        to_jsonb(legacy_value::numeric / 100),
        true
      );
    END IF;
    i := i + 2;
  END LOOP;

  NEW := jsonb_populate_record(NEW, updated_record);
  RETURN NEW;
END;
$$;

CREATE TRIGGER branch_transfer_sync_taka_compat
BEFORE INSERT OR UPDATE ON branch_transfer_sync
FOR EACH ROW EXECUTE FUNCTION sync_legacy_poisha_to_taka('amount_paisa', 'amount_taka');

CREATE TRIGGER server_journal_lines_taka_compat
BEFORE INSERT OR UPDATE ON server_journal_lines
FOR EACH ROW EXECUTE FUNCTION sync_legacy_poisha_to_taka(
  'debit_paisa', 'debit_taka', 'credit_paisa', 'credit_taka'
);

CREATE TRIGGER server_ledger_accounts_taka_compat
BEFORE INSERT OR UPDATE ON server_ledger_accounts
FOR EACH ROW EXECUTE FUNCTION sync_legacy_poisha_to_taka('balance_paisa', 'balance_taka');

CREATE TRIGGER server_savings_products_taka_compat
BEFORE INSERT OR UPDATE ON server_savings_products
FOR EACH ROW EXECUTE FUNCTION sync_legacy_poisha_to_taka('minimum_balance_paisa', 'minimum_balance_taka');

CREATE TRIGGER server_savings_accounts_taka_compat
BEFORE INSERT OR UPDATE ON server_savings_accounts
FOR EACH ROW EXECUTE FUNCTION sync_legacy_poisha_to_taka('balance_paisa', 'balance_taka');

CREATE TRIGGER server_loan_applications_taka_compat
BEFORE INSERT OR UPDATE ON server_loan_applications
FOR EACH ROW EXECUTE FUNCTION sync_legacy_poisha_to_taka(
  'requested_principal_paisa', 'requested_principal_taka',
  'approved_principal_paisa', 'approved_principal_taka'
);

CREATE TRIGGER server_savings_transactions_taka_compat
BEFORE INSERT OR UPDATE ON server_savings_transactions
FOR EACH ROW EXECUTE FUNCTION sync_legacy_poisha_to_taka(
  'amount_paisa', 'amount_taka', 'balance_after_paisa', 'balance_after_taka'
);

CREATE TRIGGER server_loans_taka_compat
BEFORE INSERT OR UPDATE ON server_loans
FOR EACH ROW EXECUTE FUNCTION sync_legacy_poisha_to_taka(
  'principal_paisa', 'principal_taka',
  'installment_amount_paisa', 'installment_amount_taka',
  'total_interest_paisa', 'total_interest_taka',
  'total_due_paisa', 'total_due_taka',
  'outstanding_paisa', 'outstanding_taka',
  'principal_outstanding_paisa', 'principal_outstanding_taka',
  'interest_outstanding_paisa', 'interest_outstanding_taka'
);

CREATE TRIGGER server_loan_installments_taka_compat
BEFORE INSERT OR UPDATE ON server_loan_installments
FOR EACH ROW EXECUTE FUNCTION sync_legacy_poisha_to_taka(
  'due_amount_paisa', 'due_amount_taka',
  'principal_due_paisa', 'principal_due_taka',
  'interest_due_paisa', 'interest_due_taka',
  'principal_paid_paisa', 'principal_paid_taka',
  'interest_paid_paisa', 'interest_paid_taka'
);

CREATE TRIGGER server_loan_repayments_taka_compat
BEFORE INSERT OR UPDATE ON server_loan_repayments
FOR EACH ROW EXECUTE FUNCTION sync_legacy_poisha_to_taka(
  'amount_paisa', 'amount_taka', 'outstanding_after_paisa', 'outstanding_after_taka'
);

CREATE TRIGGER server_loan_repayment_allocations_taka_compat
BEFORE INSERT OR UPDATE ON server_loan_repayment_allocations
FOR EACH ROW EXECUTE FUNCTION sync_legacy_poisha_to_taka(
  'principal_paisa', 'principal_taka', 'interest_paisa', 'interest_taka'
);

CREATE TRIGGER server_branch_cash_openings_taka_compat
BEFORE INSERT OR UPDATE ON server_branch_cash_openings
FOR EACH ROW EXECUTE FUNCTION sync_legacy_poisha_to_taka(
  'opening_amount_paisa', 'opening_amount_taka'
);

CREATE TRIGGER server_cash_movements_taka_compat
BEFORE INSERT OR UPDATE ON server_cash_movements
FOR EACH ROW EXECUTE FUNCTION sync_legacy_poisha_to_taka('amount_paisa', 'amount_taka');

CREATE TRIGGER server_cash_day_closings_taka_compat
BEFORE INSERT OR UPDATE ON server_cash_day_closings
FOR EACH ROW EXECUTE FUNCTION sync_legacy_poisha_to_taka(
  'opening_cash_paisa', 'opening_cash_taka',
  'expected_closing_paisa', 'expected_closing_taka',
  'counted_closing_paisa', 'counted_closing_taka',
  'variance_paisa', 'variance_taka'
);
