-- Legacy receipts have no historical wire version or payload digest.
ALTER TABLE notification_event_receipts
 ADD COLUMN schema_version smallint,
 ADD COLUMN source_service varchar(20),
 ADD COLUMN payload_sha256 bytea;
ALTER TABLE notification_event_receipts ADD CONSTRAINT chk_notification_receipt_metadata CHECK (
 (schema_version IS NULL AND source_service IS NULL AND payload_sha256 IS NULL)
 OR (schema_version IS NOT NULL AND schema_version=4 AND source_service IS NOT NULL
 AND source_service IN ('MEMBER','ASSET','INVENTORY','WORKORDER','AI')
 AND payload_sha256 IS NOT NULL AND octet_length(payload_sha256)=32)
);
