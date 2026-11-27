-- Align initial registry entries with the exact Android v1 event envelopes.
UPDATE sync_event_schemas
SET aggregate_type='ACCOUNT_HEAD', required_payload_fields=ARRAY[]::TEXT[]
WHERE event_type='ACCOUNT_HEAD_CREATED' AND aggregate_type='LEDGER_ACCOUNT_HEAD' AND schema_version=1;

UPDATE sync_event_schemas
SET required_payload_fields=ARRAY['id','code']
WHERE event_type='LOAN_PRODUCT_CREATED' AND aggregate_type='LOAN_PRODUCT' AND schema_version=1;
