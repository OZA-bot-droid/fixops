ALTER TABLE notification_event_outbox ADD COLUMN reporter_home_location_id BIGINT CHECK (reporter_home_location_id>0);
-- Existing historical incomplete rows remain parked; never infer home from target/current resident.
ALTER TABLE notification_event_outbox ADD CONSTRAINT chk_outbox_home_scope CHECK (
 (reporter_occupancy_version IS NULL AND reporter_home_location_id IS NULL)
 OR (reporter_occupancy_version IS NOT NULL AND reporter_home_location_id IS NOT NULL AND complex_id IS NOT NULL)
) NOT VALID;
CREATE OR REPLACE FUNCTION capture_report_notification_event() RETURNS trigger LANGUAGE plpgsql AS $$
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
           reporter_member_id,reporter_occupancy_version,event_type,reporter_home_location_id)
        VALUES (NEW.id,NEW.work_order_id,NEW.organization_id,NEW.complex_id,NEW.location_id,
                NEW.reported_by,NEW.reporter_occupancy_version,kind,NEW.reporter_home_location_id)
        ON CONFLICT (report_id,event_type) DO NOTHING;
    END IF;
    RETURN NEW;
END;
$$;

CREATE OR REPLACE FUNCTION capture_technician_assignment_notification() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 INSERT INTO notification_event_outbox
 (report_id,work_order_id,organization_id,complex_id,location_id,reporter_member_id,reporter_occupancy_version,event_type,assignment_history_id,assigned_technician_id,reporter_home_location_id)
 SELECT NULL,w.id,w.organization_id,w.complex_id,w.location_id,w.reported_by,r.reporter_occupancy_version,'WORK_ORDER_ASSIGNED',NEW.id,NEW.to_technician_id,r.reporter_home_location_id
 FROM work_order w LEFT JOIN report r ON r.work_order_id=w.id
 WHERE w.id=NEW.work_order_id
 ON CONFLICT (assignment_history_id) DO NOTHING;
 RETURN NEW;
END;
$$;

CREATE FUNCTION guard_notification_outbox_home() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF OLD.reporter_home_location_id IS DISTINCT FROM NEW.reporter_home_location_id THEN
  RAISE EXCEPTION 'Outbox reporter home is immutable' USING ERRCODE='23514';
 END IF;
 RETURN NEW;
END;
$$;
CREATE TRIGGER trg_outbox_home_immutable BEFORE UPDATE OF reporter_home_location_id ON notification_event_outbox
 FOR EACH ROW EXECUTE FUNCTION guard_notification_outbox_home();
