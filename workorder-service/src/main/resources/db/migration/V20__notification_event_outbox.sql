-- Immutable source identity for notification delivery; do not infer occupancy at delivery.
-- An outbox insert commits or rolls back with the report state transition.
CREATE TABLE notification_event_outbox (
    event_id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    report_id BIGINT NOT NULL REFERENCES report(id),
    work_order_id BIGINT,
    organization_id BIGINT NOT NULL CHECK (organization_id > 0),
    complex_id BIGINT CHECK (complex_id > 0),
    location_id BIGINT NOT NULL CHECK (location_id > 0),
    reporter_member_id BIGINT NOT NULL CHECK (reporter_member_id > 0),
    reporter_occupancy_version BIGINT CHECK (reporter_occupancy_version > 0),
    event_type VARCHAR(40) NOT NULL CHECK (event_type IN
      ('WORK_ORDER_REPORTED','WORK_ORDER_ASSIGNED','WORK_ORDER_COMPLETED')),
    occurred_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    delivered_at TIMESTAMPTZ,
    UNIQUE (report_id,event_type),
    CHECK (reporter_occupancy_version IS NULL OR complex_id IS NOT NULL)
);
CREATE INDEX idx_notification_outbox_pending ON notification_event_outbox(occurred_at,event_id)
 WHERE delivered_at IS NULL;

CREATE FUNCTION capture_report_notification_event() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE kind text;
BEGIN
    IF TG_OP = 'INSERT' THEN
        IF NEW.status = 'REPORTED' THEN kind := 'WORK_ORDER_REPORTED'; END IF;
    ELSE
        IF OLD.reported_by IS DISTINCT FROM NEW.reported_by
           OR OLD.reporter_occupancy_version IS DISTINCT FROM NEW.reporter_occupancy_version
           OR OLD.organization_id IS DISTINCT FROM NEW.organization_id
           OR OLD.complex_id IS DISTINCT FROM NEW.complex_id THEN
            RAISE EXCEPTION 'Report source identity is immutable' USING ERRCODE='23514';
        END IF;
        IF OLD.status IS DISTINCT FROM NEW.status THEN
            IF NEW.status = 'ASSIGNED' THEN kind := 'WORK_ORDER_ASSIGNED';
            ELSIF NEW.status = 'COMPLETED' THEN kind := 'WORK_ORDER_COMPLETED';
            END IF;
        END IF;
    END IF;
    IF kind IS NOT NULL THEN
        INSERT INTO notification_event_outbox
          (report_id,work_order_id,organization_id,complex_id,location_id,
           reporter_member_id,reporter_occupancy_version,event_type)
        VALUES (NEW.id,NEW.work_order_id,NEW.organization_id,NEW.complex_id,NEW.location_id,
                NEW.reported_by,NEW.reporter_occupancy_version,kind)
        ON CONFLICT (report_id,event_type) DO NOTHING;
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER trg_capture_report_notification_event
 AFTER INSERT OR UPDATE OF status,reported_by,reporter_occupancy_version,organization_id,complex_id
 ON report FOR EACH ROW EXECUTE FUNCTION capture_report_notification_event();
-- No backfill: existing reports must not generate new delivery events retroactively.
-- No relay: delivery stays disabled until recipient validation and retry contract are implemented.
