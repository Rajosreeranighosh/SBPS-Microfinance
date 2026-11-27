UPDATE sync_event_schemas
SET required_payload_fields=ARRAY[
  'applicationId','loanNumber','principalPoisha','installmentAmountPoisha',
  'totalInterestPoisha','totalDuePoisha','installmentCount','installments'
]
WHERE event_type='LOAN_DISBURSED' AND aggregate_type='LOAN' AND schema_version=1;

UPDATE sync_event_schemas
SET required_payload_fields=ARRAY[
  'repaymentId','receiptNumber','loanId','amountPoisha','idempotencyKey','allocations'
]
WHERE event_type='REPAYMENT_POSTED' AND aggregate_type='LOAN_REPAYMENT' AND schema_version=1;
