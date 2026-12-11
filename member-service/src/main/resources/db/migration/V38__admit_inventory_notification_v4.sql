-- Inventory rows are candidates only: public inbox must verify live source ACL.
ALTER TABLE member_notifications DROP CONSTRAINT chk_notification_v4_admission_closed;
ALTER TABLE member_notifications ADD CONSTRAINT chk_notification_v4_admission_closed CHECK (
 schema_version IS NULL OR (schema_version=4 AND occupancy_version IS NULL AND recipient_home_location_id IS NULL AND (
 (event_type='ASSET_REGISTERED' AND source_service='ASSET' AND resource_type='ASSET' AND location_id IS NOT NULL AND recipient_role IN ('ADMIN','TECHNICIAN'))
 OR (source_service='INVENTORY' AND resource_type='PART_REQUEST' AND complex_id IS NULL AND location_id IS NULL AND (
 (event_type='INVENTORY_REQUESTED' AND recipient_role='ADMIN') OR (event_type='INVENTORY_REQUEST_DECIDED' AND recipient_role IN ('ADMIN','TECHNICIAN'))))
 ))
);
CREATE OR REPLACE VIEW candidate_notification_v4_visibility AS
SELECT n.id,n.event_id,n.recipient_membership_id,n.recipient_role,n.complex_id,n.location_id,
       n.event_type,n.resource_id,n.created_at,n.read_at,om.member_id,om.organization_id,
       n.occupancy_version,n.recipient_home_location_id,n.operation_id,n.source_service,n.resource_type
FROM member_notifications n
JOIN organization_members om ON om.id=n.recipient_membership_id AND om.status='ACTIVE' AND om.role=n.recipient_role
JOIN organizations o ON o.id=om.organization_id AND o.status='ACTIVE'
JOIN members m ON m.id=om.member_id AND m.account_type='PERSONAL' AND m.email_verified AND NOT m.platform_admin
WHERE n.schema_version=4 AND n.occupancy_version IS NULL AND n.recipient_home_location_id IS NULL
AND (
    (n.event_type IN ('ASSET_REGISTERED','BOOKING_CONFIRMED')
      AND ((o.kind='FACTORY' AND n.complex_id IS NULL)
        OR (o.kind='BUILDING' AND om.role IN ('ADMIN','TECHNICIAN') AND EXISTS (
          SELECT 1 FROM member_complex_access a
          JOIN complex_managements cm ON cm.organization_id=o.id AND cm.complex_id=a.complex_id AND cm.status='ACTIVE'
          JOIN apartment_complexes c ON c.id=a.complex_id AND c.verification_status='VERIFIED'
          WHERE a.organization_member_id=om.id AND a.complex_id=n.complex_id AND a.status='ACTIVE' AND a.access_scope=om.role)))
      AND (om.role='TECHNICIAN'
        OR (om.role='USER' AND o.kind='FACTORY' AND n.event_type='BOOKING_CONFIRMED')
        OR (om.role='ADMIN' AND (EXISTS(SELECT 1 FROM organization_admin_owners own
              WHERE own.organization_id=o.id AND own.owner_member_id=om.member_id)
          OR EXISTS(SELECT 1 FROM organization_member_permissions g
              WHERE g.organization_member_id=om.id AND g.permission_code=CASE n.event_type
                WHEN 'ASSET_REGISTERED' THEN 'ASSET_READ' ELSE 'BOOKING_READ' END
              AND g.complex_id IS NOT DISTINCT FROM n.complex_id)))))
    OR (n.event_type IN ('INVENTORY_REQUESTED','INVENTORY_REQUEST_DECIDED')
      AND n.complex_id IS NULL AND n.location_id IS NULL
      AND ((om.role='ADMIN' AND (EXISTS(SELECT 1 FROM organization_admin_owners own
              WHERE own.organization_id=o.id AND own.owner_member_id=om.member_id)
          OR EXISTS(SELECT 1 FROM organization_member_permissions g WHERE g.organization_member_id=om.id
              AND g.permission_code='PART_REQUEST_READ' AND g.complex_id IS NULL)))
        OR (om.role='TECHNICIAN' AND n.event_type='INVENTORY_REQUEST_DECIDED' AND (o.kind='FACTORY' OR (o.kind='BUILDING' AND EXISTS (SELECT 1 FROM member_complex_access a JOIN complex_managements cm ON cm.organization_id=o.id AND cm.complex_id=a.complex_id AND cm.status='ACTIVE' JOIN apartment_complexes c ON c.id=a.complex_id AND c.verification_status='VERIFIED' WHERE a.organization_member_id=om.id AND a.status='ACTIVE' AND a.access_scope='TECHNICIAN'))))))
);
COMMENT ON VIEW candidate_notification_v4_visibility IS 'Staged Member-local eligibility only. Not a public authorization view; must not be exposed before source ACL and scope checks.';

