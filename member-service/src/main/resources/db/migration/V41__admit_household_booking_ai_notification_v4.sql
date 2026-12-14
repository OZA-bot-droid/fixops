-- Per-domain admission. Runtime flags remain false by default. Legacy public view unchanged.
ALTER TABLE member_notifications DROP CONSTRAINT chk_notification_v4_admission_closed;
ALTER TABLE member_notifications ADD CONSTRAINT chk_notification_v4_admission_closed CHECK (
 schema_version IS NULL OR (schema_version=4 AND (
 (occupancy_version IS NULL AND recipient_home_location_id IS NULL AND (
 (event_type='ASSET_REGISTERED' AND source_service='ASSET' AND resource_type='ASSET' AND location_id IS NOT NULL AND recipient_role IN ('ADMIN','TECHNICIAN'))
 OR (source_service='INVENTORY' AND resource_type='PART_REQUEST' AND complex_id IS NULL AND location_id IS NULL AND (
 (event_type='INVENTORY_REQUESTED' AND recipient_role='ADMIN') OR (event_type='INVENTORY_REQUEST_DECIDED' AND recipient_role IN ('ADMIN','TECHNICIAN'))))
 OR (event_type='BOOKING_CONFIRMED' AND source_service='WORKORDER' AND resource_type='BOOKING' AND location_id IS NOT NULL AND operation_id IS NULL AND recipient_role IN ('ADMIN','TECHNICIAN','USER'))
 OR (event_type='AI_DOCUMENT_INDEXED' AND source_service='AI' AND resource_type='RAG_DOCUMENT' AND location_id IS NULL AND operation_id IS NOT NULL AND recipient_role='ADMIN')
 ))
 OR (event_type='BOOKING_CONFIRMED' AND source_service='WORKORDER' AND resource_type='BOOKING'
 AND recipient_role='USER' AND operation_id IS NULL AND complex_id IS NOT NULL AND occupancy_version IS NOT NULL
 AND recipient_home_location_id IS NOT NULL AND location_id IS NOT NULL AND location_id=recipient_home_location_id)
 ))
);
-- Only local candidates; live source checks are mandatory in the application.
CREATE VIEW candidate_notification_v4_extra_visibility AS
SELECT n.id,n.event_id,n.event_type,n.resource_id,n.operation_id,n.created_at,n.read_at,
 om.member_id,om.id AS membership_id,om.organization_id,n.complex_id,n.occupancy_version,n.recipient_home_location_id
FROM member_notifications n
JOIN organization_members om ON om.id=n.recipient_membership_id AND om.status='ACTIVE' AND om.role=n.recipient_role
JOIN members m ON m.id=om.member_id AND NOT m.platform_admin
JOIN organizations o ON o.id=om.organization_id AND o.status='ACTIVE'
WHERE n.schema_version=4 AND (
 (n.event_type='BOOKING_CONFIRMED' AND m.account_type='HOUSEHOLD' AND om.role='USER' AND o.kind='BUILDING'
 AND NOT m.must_change_password AND EXISTS(
 SELECT 1 FROM household_accounts h JOIN household_occupancies ho ON ho.member_id=h.member_id AND ho.occupancy_version=h.occupancy_version AND ho.ended_at IS NULL
 JOIN complex_managements cm ON cm.organization_id=h.organization_id AND cm.complex_id=h.complex_id AND cm.status='ACTIVE'
 JOIN apartment_complexes c ON c.id=h.complex_id AND c.verification_status='VERIFIED'
 WHERE h.member_id=om.member_id AND h.organization_id=om.organization_id AND h.complex_id=n.complex_id
 AND h.occupancy_status='ACTIVE' AND h.occupancy_version=n.occupancy_version AND h.location_id=n.recipient_home_location_id AND h.location_id=n.location_id))
 OR (n.event_type='AI_DOCUMENT_INDEXED' AND m.account_type='PERSONAL' AND m.email_verified AND om.role='ADMIN' AND n.occupancy_version IS NULL
 AND EXISTS(SELECT 1 FROM admin_permission_catalog p WHERE p.code='AI_DOCUMENT_READ' AND (
 (o.kind='FACTORY' AND n.complex_id IS NULL AND p.factory_allowed)
 OR (o.kind='BUILDING' AND EXISTS(SELECT 1 FROM member_complex_access a JOIN complex_managements cm ON cm.organization_id=o.id AND cm.complex_id=a.complex_id AND cm.status='ACTIVE'
 JOIN apartment_complexes c ON c.id=a.complex_id AND c.verification_status='VERIFIED'
 WHERE a.organization_member_id=om.id AND a.complex_id=n.complex_id AND a.status='ACTIVE' AND a.access_scope='ADMIN')))
 AND (EXISTS(SELECT 1 FROM organization_admin_owners own WHERE own.organization_id=o.id AND own.owner_member_id=om.member_id)
 OR EXISTS(SELECT 1 FROM organization_member_permissions g WHERE g.organization_member_id=om.id AND g.permission_code=p.code
 AND g.complex_id IS NOT DISTINCT FROM CASE WHEN o.kind='BUILDING' AND p.building_scope='COMPLEX' THEN n.complex_id ELSE NULL END))))
);
