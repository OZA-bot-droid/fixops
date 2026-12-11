-- Capture immutable request transitions in the same transaction as part_request.
-- No historical backfill; publishing remains disabled until Member admission is ready.
CREATE TABLE inventory_notification_outbox (
 event_id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
 request_id bigint NOT NULL CHECK (request_id>0),
 organization_id bigint NOT NULL CHECK (organization_id>0),
 requester_member_id bigint NOT NULL CHECK (requester_member_id>0),
 actor_member_id bigint NOT NULL CHECK (actor_member_id>0),
 event_type varchar(40) NOT NULL,
 decision varchar(16),
 occurred_at timestamptz NOT NULL DEFAULT clock_timestamp(),
 published_at timestamptz,
 publish_claim uuid,
 publish_error varchar(40),
 attempt_count integer NOT NULL DEFAULT 0 CHECK (attempt_count>=0),
 next_attempt_at timestamptz NOT NULL DEFAULT now(),
 CHECK ((event_type='INVENTORY_REQUESTED' AND decision IS NULL)
 OR (event_type='INVENTORY_REQUEST_DECIDED' AND decision IS NOT NULL AND decision IN ('APPROVED','REJECTED')))
);
CREATE INDEX ix_inventory_notification_pending ON inventory_notification_outbox(next_attempt_at, occurred_at, event_id) WHERE published_at IS NULL;
CREATE FUNCTION capture_inventory_notification() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF TG_OP='INSERT' THEN
   IF NEW.status='REQUESTED' THEN
     INSERT INTO inventory_notification_outbox(request_id,organization_id,requester_member_id,actor_member_id,event_type)
     VALUES (NEW.id,NEW.organization_id,NEW.requested_by,NEW.requested_by,'INVENTORY_REQUESTED');
   END IF;
 ELSIF OLD.status IS DISTINCT FROM NEW.status AND NEW.status IN ('APPROVED','REJECTED') THEN
   INSERT INTO inventory_notification_outbox(request_id,organization_id,requester_member_id,actor_member_id,event_type,decision)
   VALUES (NEW.id,NEW.organization_id,NEW.requested_by,NEW.decided_by,'INVENTORY_REQUEST_DECIDED',NEW.status);
 END IF;
 RETURN NEW;
END;
$$;
CREATE TRIGGER trg_inventory_notification AFTER INSERT OR UPDATE OF status ON part_request
 FOR EACH ROW EXECUTE FUNCTION capture_inventory_notification();
