CREATE TABLE notification_event_receipts (
 event_id UUID PRIMARY KEY,
 received_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
