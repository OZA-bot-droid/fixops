-- Permit only explicitly versioned household rows matching a live occupancy.
-- Keep V25 unchanged. API visibility remains separately gated.
CREATE OR REPLACE FUNCTION guard_notification_occupancy() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE recipient_type text;
BEGIN
 SELECT m.account_type INTO recipient_type FROM organization_members om JOIN members m ON m.id=om.member_id WHERE om.id=NEW.recipient_membership_id;
 IF recipient_type='PERSONAL' AND NEW.occupancy_version IS NULL THEN RETURN NEW; END IF;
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
 AND h.complex_id=NEW.complex_id AND h.location_id=NEW.location_id
 ) THEN RETURN NEW; END IF;
 RAISE EXCEPTION 'Invalid notification occupancy scope' USING ERRCODE='23514';
END;
$$;
