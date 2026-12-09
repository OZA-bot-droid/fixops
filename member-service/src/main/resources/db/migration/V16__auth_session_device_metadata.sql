ALTER TABLE auth_sessions ADD COLUMN device_label VARCHAR(80) NOT NULL DEFAULT 'Unknown';
ALTER TABLE auth_sessions ADD COLUMN last_refreshed_at TIMESTAMPTZ;
CREATE INDEX idx_auth_sessions_active_member ON auth_sessions(member_id, created_at DESC) WHERE revoked = false;
