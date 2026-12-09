-- Keep target location separate from the immutable recipient home.
ALTER TABLE member_notifications ADD COLUMN recipient_home_location_id BIGINT CHECK (recipient_home_location_id>0);
ALTER TABLE member_notifications ADD CONSTRAINT chk_notification_home_scope CHECK (
 (occupancy_version IS NULL AND recipient_home_location_id IS NULL)
 OR (occupancy_version IS NOT NULL AND recipient_home_location_id IS NOT NULL AND complex_id IS NOT NULL AND recipient_role='USER')
) NOT VALID;
-- No backfill: older household rows without a trusted home remain invisible.
CREATE OR REPLACE VIEW visible_member_notifications AS
SELECT id,event_id,recipient_membership_id,recipient_role,complex_id,location_id,event_type,resource_id,created_at,read_at,member_id,organization_id,occupancy_version,CAST(NULL AS bigint) AS recipient_home_location_id
FROM visible_member_notifications_personal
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

CREATE OR REPLACE FUNCTION guard_notification_occupancy() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE recipient_type text;
BEGIN
 SELECT m.account_type INTO recipient_type FROM organization_members om JOIN members m ON m.id=om.member_id WHERE om.id=NEW.recipient_membership_id;
 IF recipient_type='PERSONAL' AND NEW.occupancy_version IS NULL AND NEW.recipient_home_location_id IS NULL THEN RETURN NEW; END IF;
 IF recipient_type='HOUSEHOLD' AND NEW.occupancy_version IS NOT NULL AND NEW.recipient_role='USER'
 AND EXISTS(
 SELECT 1 FROM organization_members om
 JOIN household_accounts h ON h.member_id=om.member_id AND h.organization_id=om.organization_id
 JOIN household_occupancies ho ON ho.member_id=h.member_id AND ho.occupancy_version=h.occupancy_version AND ho.ended_at IS NULL
 JOIN members m ON m.id=h.member_id AND NOT m.must_change_password
 JOIN organizations o ON o.id=h.organization_id AND o.status='ACTIVE' AND o.kind='BUILDING'
 JOIN complex_managements cm ON cm.organization_id=h.organization_id AND cm.complex_id=h.complex_id AND cm.status='ACTIVE'
 JOIN apartment_complexes c ON c.id=h.complex_id AND c.verification_status='VERIFIED'
 WHERE om.id=NEW.recipient_membership_id AND om.status='ACTIVE' AND om.role='USER'
 AND h.occupancy_status='ACTIVE' AND h.occupancy_version=NEW.occupancy_version
 AND h.complex_id=NEW.complex_id AND h.location_id=NEW.recipient_home_location_id
 ) THEN RETURN NEW; END IF;
 RAISE EXCEPTION 'Invalid notification occupancy scope' USING ERRCODE='23514';
END;
$$;

DROP TRIGGER trg_notification_occupancy_insert ON member_notifications;
CREATE TRIGGER trg_notification_occupancy_insert BEFORE INSERT OR UPDATE OF recipient_membership_id,recipient_role,occupancy_version,recipient_home_location_id,complex_id,location_id
 ON member_notifications FOR EACH ROW EXECUTE FUNCTION guard_notification_occupancy();
CREATE FUNCTION guard_notification_home_identity() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF OLD.occupancy_version IS NOT NULL AND (
 OLD.occupancy_version IS DISTINCT FROM NEW.occupancy_version OR
 OLD.recipient_home_location_id IS DISTINCT FROM NEW.recipient_home_location_id OR
 OLD.recipient_membership_id IS DISTINCT FROM NEW.recipient_membership_id OR
 OLD.complex_id IS DISTINCT FROM NEW.complex_id OR
 OLD.location_id IS DISTINCT FROM NEW.location_id OR
 OLD.recipient_role IS DISTINCT FROM NEW.recipient_role) THEN
 RAISE EXCEPTION 'Household notification identity is immutable' USING ERRCODE='23514';
 END IF;
 RETURN NEW;
END;
$$;
CREATE TRIGGER trg_notification_home_identity BEFORE UPDATE ON member_notifications
 FOR EACH ROW EXECUTE FUNCTION guard_notification_home_identity();
