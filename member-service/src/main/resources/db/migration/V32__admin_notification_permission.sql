-- Live visibility is checked again when reading or marking notifications.
CREATE OR REPLACE VIEW visible_member_notifications AS
SELECT p.id,p.event_id,p.recipient_membership_id,p.recipient_role,p.complex_id,p.location_id,p.event_type,p.resource_id,p.created_at,p.read_at,p.member_id,p.organization_id,p.occupancy_version,CAST(NULL AS bigint) AS recipient_home_location_id
FROM visible_member_notifications_personal p
WHERE p.recipient_role<>'ADMIN' OR (
  EXISTS(SELECT 1 FROM members u WHERE u.id=p.member_id AND NOT u.platform_admin)
  AND (EXISTS(SELECT 1 FROM organization_admin_owners own WHERE own.organization_id=p.organization_id AND own.owner_member_id=p.member_id)
    OR (p.event_type='WORK_ORDER_REPORTED' AND EXISTS(SELECT 1 FROM organization_member_permissions g
      WHERE g.organization_member_id=p.recipient_membership_id AND g.permission_code='REPORT_READ'
        AND g.complex_id IS NOT DISTINCT FROM p.complex_id)))
)
UNION ALL
SELECT n.id,n.event_id,n.recipient_membership_id,n.recipient_role,n.complex_id,n.location_id,n.event_type,n.resource_id,n.created_at,n.read_at,om.member_id,om.organization_id,n.occupancy_version,n.recipient_home_location_id
FROM member_notifications n
JOIN organization_members om ON om.id=n.recipient_membership_id AND om.status='ACTIVE' AND om.role='USER' AND n.recipient_role='USER'
JOIN members m ON m.id=om.member_id AND m.account_type='HOUSEHOLD' AND NOT m.must_change_password
JOIN organizations o ON o.id=om.organization_id AND o.status='ACTIVE' AND o.kind='BUILDING'
JOIN household_accounts h ON h.member_id=om.member_id AND h.organization_id=om.organization_id AND h.complex_id=n.complex_id
 AND h.occupancy_status='ACTIVE' AND h.occupancy_version=n.occupancy_version
JOIN household_occupancies ho ON ho.member_id=h.member_id AND ho.occupancy_version=h.occupancy_version AND ho.ended_at IS NULL
JOIN complex_managements cm ON cm.organization_id=h.organization_id AND cm.complex_id=h.complex_id AND cm.status='ACTIVE'
JOIN apartment_complexes c ON c.id=h.complex_id AND c.verification_status='VERIFIED'
WHERE n.occupancy_version IS NOT NULL AND n.recipient_home_location_id=h.location_id;
