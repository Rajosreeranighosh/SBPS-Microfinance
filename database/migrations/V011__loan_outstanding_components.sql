ALTER TABLE server_loans
  ADD COLUMN principal_outstanding_paisa BIGINT NOT NULL DEFAULT 0 CHECK (principal_outstanding_paisa >= 0),
  ADD COLUMN interest_outstanding_paisa BIGINT NOT NULL DEFAULT 0 CHECK (interest_outstanding_paisa >= 0);

UPDATE server_loans
SET principal_outstanding_paisa=principal_paisa,
    interest_outstanding_paisa=total_interest_paisa;

ALTER TABLE server_loans
  ADD CONSTRAINT server_loans_outstanding_components_check
  CHECK (outstanding_paisa = principal_outstanding_paisa + interest_outstanding_paisa);
