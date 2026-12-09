ALTER TABLE notification_event_outbox ADD COLUMN attempt_count INTEGER NOT NULL DEFAULT 0 CHECK (attempt_count>=0),
 ADD COLUMN next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT now();
CREATE INDEX idx_notification_outbox_retry ON notification_event_outbox(next_attempt_at,occurred_at,event_id)
 WHERE delivered_at IS NULL AND reporter_occupancy_version IS NULL;
