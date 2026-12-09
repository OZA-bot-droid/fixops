-- Personal sessions remain NULL. Future household sessions are bound to an existing occupancy.
ALTER TABLE auth_sessions ADD COLUMN occupancy_version BIGINT CHECK (occupancy_version > 0);
ALTER TABLE auth_sessions ADD CONSTRAINT fk_auth_session_occupancy
    FOREIGN KEY (member_id, occupancy_version)
    REFERENCES household_occupancies(member_id, occupancy_version);
CREATE INDEX idx_auth_session_occupancy ON auth_sessions(member_id, occupancy_version)
    WHERE revoked = false;
