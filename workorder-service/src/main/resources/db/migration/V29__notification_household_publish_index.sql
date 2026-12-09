-- Support eligible personal and household publisher scans without rewriting historical rows.
CREATE INDEX idx_notification_publish_scoped_pending
 ON notification_event_outbox(next_attempt_at,occurred_at,event_id)
 WHERE delivered_at IS NULL AND published_at IS NULL
 AND ((reporter_occupancy_version IS NULL AND reporter_home_location_id IS NULL)
      OR (reporter_occupancy_version > 0 AND reporter_home_location_id > 0 AND complex_id > 0));
