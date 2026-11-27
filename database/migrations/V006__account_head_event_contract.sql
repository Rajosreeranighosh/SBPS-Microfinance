UPDATE sync_event_schemas
SET required_payload_fields=ARRAY['id','code','nameBn','accountClass','normalSide','isCashOrBank']
WHERE event_type='ACCOUNT_HEAD_CREATED' AND aggregate_type='ACCOUNT_HEAD' AND schema_version=1;
