-- Broker acceptance is not consumer delivery. Preserve old HTTP delivery state.
ALTER TABLE notification_event_outbox
 ADD COLUMN published_at TIMESTAMPTZ,
 ADD COLUMN publish_claim UUID,
 ADD COLUMN publish_error VARCHAR(40);
CREATE INDEX idx_notification_publish_pending ON notification_event_outbox(next_attempt_at,occurred_at,event_id)
 WHERE delivered_at IS NULL AND published_at IS NULL AND reporter_occupancy_version IS NULL;
