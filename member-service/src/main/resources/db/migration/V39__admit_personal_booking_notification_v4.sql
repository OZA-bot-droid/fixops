-- Admit only personal booking rows; V38 candidate view remains unchanged.
-- Household, AI and join admission stays closed.
ALTER TABLE member_notifications DROP CONSTRAINT chk_notification_v4_admission_closed;
ALTER TABLE member_notifications ADD CONSTRAINT chk_notification_v4_admission_closed CHECK (
 schema_version IS NULL OR (schema_version=4 AND occupancy_version IS NULL AND recipient_home_location_id IS NULL AND (
 (event_type='ASSET_REGISTERED' AND source_service='ASSET' AND resource_type='ASSET' AND location_id IS NOT NULL AND recipient_role IN ('ADMIN','TECHNICIAN'))
 OR (source_service='INVENTORY' AND resource_type='PART_REQUEST' AND complex_id IS NULL AND location_id IS NULL AND (
 (event_type='INVENTORY_REQUESTED' AND recipient_role='ADMIN') OR (event_type='INVENTORY_REQUEST_DECIDED' AND recipient_role IN ('ADMIN','TECHNICIAN'))))
 OR (event_type='BOOKING_CONFIRMED' AND source_service='WORKORDER' AND resource_type='BOOKING'
     AND location_id IS NOT NULL AND operation_id IS NULL AND recipient_role IN ('ADMIN','TECHNICIAN','USER'))
 ))
);
