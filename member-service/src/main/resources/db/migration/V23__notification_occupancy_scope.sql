-- Personal notifications remain unversioned. Never infer a household recipient
-- from current occupancy for an old or delayed event.
ALTER TABLE member_notifications ADD COLUMN occupancy_version BIGINT CHECK (occupancy_version > 0);
CREATE INDEX idx_notification_occupancy ON member_notifications
 (recipient_membership_id, occupancy_version, complex_id, id DESC);
-- Keep the original event uniqueness, preventing a delayed event from being readdressed.
CREATE VIEW visible_member_notifications_personal AS
SELECT n.id,n.event_id,n.recipient_membership_id,n.recipient_role,n.complex_id,n.location_id,n.event_type,n.resource_id,n.created_at,n.read_at,om.member_id,om.organization_id,n.occupancy_version
FROM member_notifications n
JOIN organization_members om ON om.id=n.recipient_membership_id AND om.status='ACTIVE' AND om.role=n.recipient_role
JOIN organizations o ON o.id=om.organization_id AND o.status='ACTIVE'
JOIN members m ON m.id=om.member_id AND m.email_verified=true AND m.account_type='PERSONAL' AND n.occupancy_version IS NULL
WHERE (o.kind='FACTORY' AND n.complex_id IS NULL)
OR (o.kind='BUILDING' AND om.role IN ('ADMIN','TECHNICIAN') AND n.complex_id IS NOT NULL AND EXISTS (
 SELECT 1 FROM member_complex_access a
 JOIN complex_managements cm ON cm.complex_id=a.complex_id AND cm.organization_id=om.organization_id AND cm.status='ACTIVE'
 JOIN apartment_complexes c ON c.id=a.complex_id AND c.verification_status='VERIFIED'
 WHERE a.organization_member_id=om.id AND a.complex_id=n.complex_id AND a.status='ACTIVE'
 AND a.access_scope=om.role
));

CREATE OR REPLACE VIEW visible_member_notifications AS
SELECT id,event_id,recipient_membership_id,recipient_role,complex_id,location_id,event_type,resource_id,created_at,read_at,member_id,organization_id,occupancy_version
FROM visible_member_notifications_personal
UNION ALL
SELECT n.id,n.event_id,n.recipient_membership_id,n.recipient_role,n.complex_id,n.location_id,n.event_type,n.resource_id,n.created_at,n.read_at,om.member_id,om.organization_id,n.occupancy_version
FROM member_notifications n
JOIN organization_members om ON om.id=n.recipient_membership_id AND om.status='ACTIVE' AND om.role='USER' AND n.recipient_role='USER'
JOIN members m ON m.id=om.member_id AND m.account_type='HOUSEHOLD' AND NOT m.must_change_password
JOIN organizations o ON o.id=om.organization_id AND o.status='ACTIVE' AND o.kind='BUILDING'
JOIN household_accounts h ON h.member_id=om.member_id AND h.organization_id=om.organization_id AND h.complex_id=n.complex_id
 AND h.occupancy_status='ACTIVE' AND h.occupancy_version=n.occupancy_version
JOIN household_occupancies ho ON ho.member_id=h.member_id AND ho.occupancy_version=h.occupancy_version AND ho.ended_at IS NULL
JOIN complex_managements cm ON cm.organization_id=h.organization_id AND cm.complex_id=h.complex_id AND cm.status='ACTIVE'
JOIN apartment_complexes c ON c.id=h.complex_id AND c.verification_status='VERIFIED'
WHERE n.occupancy_version IS NOT NULL AND n.location_id=h.location_id;
-- Until the trusted producer contract carries immutable source occupancy, keep
-- household inserts disabled. Do not stamp a delayed event with the current version.
CREATE FUNCTION guard_notification_occupancy() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE recipient_type text;
BEGIN
 SELECT m.account_type INTO recipient_type FROM organization_members om JOIN members m ON m.id=om.member_id WHERE om.id=NEW.recipient_membership_id;
 IF recipient_type IS DISTINCT FROM 'PERSONAL' OR NEW.occupancy_version IS NOT NULL THEN
  RAISE EXCEPTION 'Household notification production is disabled' USING ERRCODE='23514';
 END IF;
 RETURN NEW;
END;
$$;
CREATE TRIGGER trg_notification_occupancy_insert BEFORE INSERT OR UPDATE OF recipient_membership_id,occupancy_version
 ON member_notifications FOR EACH ROW EXECUTE FUNCTION guard_notification_occupancy();
