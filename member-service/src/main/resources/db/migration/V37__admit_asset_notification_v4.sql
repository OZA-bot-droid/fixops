-- The public legacy view stays unchanged. Asset V4 is visible only via the
-- independently gated public inbox with live source ACL checks.
ALTER TABLE member_notifications DROP CONSTRAINT chk_notification_v4_admission_closed;
ALTER TABLE member_notifications ADD CONSTRAINT chk_notification_v4_admission_closed CHECK (
 schema_version IS NULL OR (schema_version=4 AND event_type='ASSET_REGISTERED'
 AND source_service='ASSET' AND resource_type='ASSET' AND location_id IS NOT NULL
 AND occupancy_version IS NULL AND recipient_home_location_id IS NULL
 AND recipient_role IN ('ADMIN','TECHNICIAN'))
);
