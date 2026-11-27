UPDATE sync_event_schemas
SET required_payload_fields=ARRAY['id','accountId','memberId','transactionType','amountPoisha','idempotencyKey']
WHERE event_type IN ('SAVINGS_DEPOSIT','SAVINGS_WITHDRAWAL')
  AND aggregate_type='SAVINGS_ACCOUNT' AND schema_version=1;
