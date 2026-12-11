-- Staged booking events; no backfill or production admission.
CREATE TABLE booking_notification_outbox (
 event_id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
 schedule_id bigint NOT NULL CHECK (schedule_id>0),
 work_order_id bigint NOT NULL CHECK (work_order_id>0),
 organization_id bigint NOT NULL CHECK (organization_id>0),
 complex_id bigint CHECK (complex_id>0),
 location_id bigint NOT NULL CHECK (location_id>0),
 requester_member_id bigint NOT NULL CHECK (requester_member_id>0),
 occurred_at timestamptz NOT NULL,
 published_at timestamptz,
 publish_claim uuid,
 publish_error varchar(40),
 attempt_count integer NOT NULL DEFAULT 0 CHECK (attempt_count>=0),
 next_attempt_at timestamptz NOT NULL DEFAULT now(),
 UNIQUE(schedule_id,occurred_at)
);
CREATE INDEX ix_booking_notification_pending ON booking_notification_outbox(next_attempt_at,occurred_at,event_id) WHERE published_at IS NULL;
CREATE FUNCTION capture_booking_notification() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF NEW.status <> 'CONFIRMED' OR NEW.confirmed_at IS NULL OR NEW.requested_by IS NULL THEN RETURN NEW; END IF;
 IF TG_OP='UPDATE' THEN
   IF OLD.status='CONFIRMED' THEN RETURN NEW; END IF;
 END IF;
 INSERT INTO booking_notification_outbox(schedule_id,work_order_id,organization_id,complex_id,location_id,requester_member_id,occurred_at)
 SELECT NEW.id,w.id,w.organization_id,w.complex_id,w.location_id,NEW.requested_by,NEW.confirmed_at
 FROM work_order w WHERE w.id=NEW.work_order_id AND w.location_id>0
 AND NOT EXISTS (SELECT 1 FROM report r WHERE r.work_order_id=w.id AND r.reported_by=NEW.requested_by AND r.reporter_occupancy_version IS NOT NULL)
 ON CONFLICT(schedule_id,occurred_at) DO NOTHING;
 RETURN NEW;
END;
$$;
CREATE TRIGGER trg_booking_notification AFTER INSERT OR UPDATE OF status ON maintenance_schedule
 FOR EACH ROW EXECUTE FUNCTION capture_booking_notification();
