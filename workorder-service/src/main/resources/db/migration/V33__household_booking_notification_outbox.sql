-- Separate source queue: older personal-only publishers never read household events.
-- No historic backfill. Existing V31 trigger and personal queue are preserved.
CREATE TABLE household_booking_notification_outbox (LIKE booking_notification_outbox INCLUDING ALL);
ALTER TABLE household_booking_notification_outbox
 ADD COLUMN requester_occupancy_version bigint NOT NULL CHECK (requester_occupancy_version>0),
 ADD COLUMN requester_home_location_id bigint NOT NULL CHECK (requester_home_location_id>0),
 ADD CONSTRAINT chk_household_booking_source_scope CHECK (complex_id IS NOT NULL AND location_id=requester_home_location_id);
CREATE FUNCTION capture_household_booking_notification() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF NEW.status <> 'CONFIRMED' OR NEW.confirmed_at IS NULL OR NEW.requested_by IS NULL THEN RETURN NEW; END IF;
 IF TG_OP='UPDATE' THEN
   IF OLD.status='CONFIRMED' THEN RETURN NEW; END IF;
 END IF;
 INSERT INTO household_booking_notification_outbox(schedule_id,work_order_id,organization_id,complex_id,location_id,
 requester_member_id,occurred_at,requester_occupancy_version,requester_home_location_id)
 SELECT NEW.id,w.id,w.organization_id,w.complex_id,w.location_id,NEW.requested_by,NEW.confirmed_at,
 r.reporter_occupancy_version,r.reporter_home_location_id
 FROM work_order w JOIN report r ON r.work_order_id=w.id AND r.reported_by=NEW.requested_by
 AND r.organization_id=w.organization_id AND r.complex_id=w.complex_id AND r.location_id=w.location_id
 WHERE w.id=NEW.work_order_id AND w.booking_owner_role='USER' AND w.complex_id IS NOT NULL
 AND w.location_id=r.reporter_home_location_id AND r.reporter_occupancy_version>0 AND r.reporter_home_location_id>0
 ON CONFLICT(schedule_id,occurred_at) DO NOTHING;
 RETURN NEW;
END;
$$;
CREATE TRIGGER trg_household_booking_notification AFTER INSERT OR UPDATE OF status ON maintenance_schedule
 FOR EACH ROW EXECUTE FUNCTION capture_household_booking_notification();
CREATE VIEW booking_notification_event_proofs AS
 SELECT event_id,schedule_id,work_order_id,organization_id,complex_id,location_id,requester_member_id,occurred_at,
 NULL::bigint AS requester_occupancy_version,NULL::bigint AS requester_home_location_id
 FROM booking_notification_outbox
 UNION ALL
 SELECT event_id,schedule_id,work_order_id,organization_id,complex_id,location_id,requester_member_id,occurred_at,
 requester_occupancy_version,requester_home_location_id FROM household_booking_notification_outbox;
