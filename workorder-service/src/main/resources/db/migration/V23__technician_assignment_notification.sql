-- Independent immutable assignment event, not a replacement for the report status event.
ALTER TABLE notification_event_outbox ALTER COLUMN report_id DROP NOT NULL;
ALTER TABLE notification_event_outbox ADD COLUMN assignment_history_id BIGINT UNIQUE REFERENCES work_order_assignment_history(id),
 ADD COLUMN assigned_technician_id BIGINT CHECK (assigned_technician_id>0);
ALTER TABLE notification_event_outbox ADD CONSTRAINT chk_notification_assignment_scope CHECK (
 (assignment_history_id IS NULL AND assigned_technician_id IS NULL AND report_id IS NOT NULL)
 OR (assignment_history_id IS NOT NULL AND assigned_technician_id IS NOT NULL AND report_id IS NULL
 AND work_order_id IS NOT NULL AND event_type='WORK_ORDER_ASSIGNED')
);
CREATE FUNCTION capture_technician_assignment_notification() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 INSERT INTO notification_event_outbox
 (report_id,work_order_id,organization_id,complex_id,location_id,reporter_member_id,reporter_occupancy_version,event_type,assignment_history_id,assigned_technician_id)
 SELECT NULL,w.id,w.organization_id,w.complex_id,w.location_id,w.reported_by,r.reporter_occupancy_version,'WORK_ORDER_ASSIGNED',NEW.id,NEW.to_technician_id
 FROM work_order w LEFT JOIN report r ON r.work_order_id=w.id
 WHERE w.id=NEW.work_order_id
 ON CONFLICT (assignment_history_id) DO NOTHING;
 RETURN NEW;
END;
$$;
CREATE TRIGGER trg_capture_technician_assignment_notification AFTER INSERT ON work_order_assignment_history
 FOR EACH ROW EXECUTE FUNCTION capture_technician_assignment_notification();
-- No backfill, no old migration edits. Household-linked assignments remain parked by publisher.
