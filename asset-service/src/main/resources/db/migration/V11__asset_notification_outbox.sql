-- Capture only new registrations; the asset insert and its outbox row commit together.
CREATE TABLE asset_notification_outbox (
 event_id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
 asset_id bigint NOT NULL UNIQUE CHECK(asset_id>0),
 organization_id bigint NOT NULL CHECK(organization_id>0),
 complex_id bigint CHECK(complex_id>0),
 location_id bigint NOT NULL CHECK(location_id>0),
 occurred_at timestamptz NOT NULL DEFAULT now(),
 published_at timestamptz,
 next_attempt_at timestamptz NOT NULL DEFAULT now(),
 publish_claim uuid,
 attempt_count bigint NOT NULL DEFAULT 0 CHECK(attempt_count>=0),
 publish_error varchar(40)
);
CREATE INDEX ix_asset_notification_pending ON asset_notification_outbox(next_attempt_at,occurred_at,event_id)
 WHERE published_at IS NULL;
CREATE FUNCTION capture_asset_registration_notification() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 INSERT INTO asset_notification_outbox(asset_id,organization_id,complex_id,location_id)
 VALUES(NEW.id,NEW.organization_id,NEW.complex_id,NEW.location_id);
 RETURN NEW;
END;
$$;
CREATE TRIGGER trg_asset_registration_notification AFTER INSERT ON asset
 FOR EACH ROW EXECUTE FUNCTION capture_asset_registration_notification();
