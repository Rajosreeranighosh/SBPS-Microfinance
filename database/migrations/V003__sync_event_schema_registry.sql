-- Versioned event contract registry. Unknown/disabled contracts are rejected before persistence.
CREATE TABLE sync_event_schemas (
  event_type VARCHAR(100) NOT NULL,
  aggregate_type VARCHAR(80) NOT NULL,
  schema_version INTEGER NOT NULL CHECK (schema_version > 0),
  processing_mode VARCHAR(40) NOT NULL CHECK (processing_mode IN ('MASTER_DATA','FINANCIAL','TRANSFER','KYC')),
  required_payload_fields TEXT[] NOT NULL DEFAULT '{}',
  enabled BOOLEAN NOT NULL DEFAULT TRUE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  PRIMARY KEY (event_type, aggregate_type, schema_version)
);

INSERT INTO sync_event_schemas(event_type,aggregate_type,schema_version,processing_mode,required_payload_fields) VALUES
('MEMBER_CREATED','MEMBER',1,'MASTER_DATA',ARRAY['id','memberNumber','nameBn']),
('CENTER_CREATED','CENTER',1,'MASTER_DATA',ARRAY['id','code','nameBn']),
('FIELD_OFFICER_CREATED','FIELD_OFFICER',1,'MASTER_DATA',ARRAY['id','employeeCode','nameBn']),
('MEMBER_GROUP_CREATED','MEMBER_GROUP',1,'MASTER_DATA',ARRAY['id','centerId','code','nameBn']),
('SAVINGS_PRODUCT_CREATED','SAVINGS_PRODUCT',1,'MASTER_DATA',ARRAY['id','code','nameBn']),
('SAVINGS_ACCOUNT_OPENED','SAVINGS_ACCOUNT',1,'MASTER_DATA',ARRAY['id','memberId','productId','accountNumber']),
('SAVINGS_DEPOSIT','SAVINGS_ACCOUNT',1,'FINANCIAL',ARRAY['id','accountId','memberId','amountPoisha','idempotencyKey']),
('SAVINGS_WITHDRAWAL','SAVINGS_ACCOUNT',1,'FINANCIAL',ARRAY['id','accountId','memberId','amountPoisha','idempotencyKey']),
('LOAN_PRODUCT_CREATED','LOAN_PRODUCT',1,'MASTER_DATA',ARRAY['id','code','nameBn']),
('LOAN_APPLICATION_SUBMITTED','LOAN_APPLICATION',1,'MASTER_DATA',ARRAY['id','memberId','productId','applicationNumber']),
('LOAN_APPLICATION_APPROVED','LOAN_APPLICATION',1,'MASTER_DATA',ARRAY['applicationId']),
('LOAN_APPLICATION_REJECTED','LOAN_APPLICATION',1,'MASTER_DATA',ARRAY['applicationId']),
('LOAN_DISBURSED','LOAN',1,'FINANCIAL',ARRAY['applicationId','loanNumber','principalPoisha','totalDuePoisha']),
('REPAYMENT_POSTED','LOAN_REPAYMENT',1,'FINANCIAL',ARRAY['repaymentId','receiptNumber','loanId','amountPoisha','idempotencyKey']),
('CASH_MOVEMENT_POSTED','BRANCH_CASH_MOVEMENT',1,'FINANCIAL',ARRAY['branchId','movementType','amountPoisha','idempotencyKey']),
('CASH_DAY_CLOSED','BRANCH_CASH_DAY_CLOSING',1,'FINANCIAL',ARRAY['branchId','businessDate','openingCashPoisha']),
('CASH_TRANSFER_INITIATED','BRANCH_CASH_TRANSFER',1,'TRANSFER',ARRAY['transferId','sourceBranchId','destinationBranchId','amountPoisha']),
('CASH_TRANSFER_RECEIVED','BRANCH_CASH_TRANSFER',1,'TRANSFER',ARRAY['transferId','destinationBranchId','amountPoisha']),
('CASH_TRANSFER_CANCELLED','BRANCH_CASH_TRANSFER',1,'TRANSFER',ARRAY['transferId','sourceBranchId','amountPoisha']),
('ACCOUNT_HEAD_CREATED','LEDGER_ACCOUNT_HEAD',1,'MASTER_DATA',ARRAY['id','code','nameBn']),
('MEMBER_KYC_PROFILE_SAVED','MEMBER_KYC',1,'KYC',ARRAY['memberId','kycStatus']),
('MEMBER_NOMINEE_ADDED','MEMBER_KYC',1,'KYC',ARRAY['memberId','nomineeId']),
('MEMBER_KYC_DOCUMENT_RECORDED','MEMBER_KYC',1,'KYC',ARRAY['memberId','documentId']);

CREATE INDEX sync_event_schemas_enabled_idx
  ON sync_event_schemas(enabled,event_type,aggregate_type,schema_version);
