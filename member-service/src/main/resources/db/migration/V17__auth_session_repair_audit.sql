-- System action audit, not attributed to a human actor. No credentials stored.
CREATE TABLE auth_session_repair_audit (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    session_id UUID NOT NULL,
    reason VARCHAR(64) NOT NULL CHECK (reason IN ('ACTIVE_REDIS_MISSING','REVOKED_REDIS_ACTIVE','EXPIRED_REDIS_ACTIVE','REDIS_OWNER_MISMATCH')),
    occurred_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp()
);
CREATE INDEX idx_auth_session_repair_audit_sid ON auth_session_repair_audit(session_id, occurred_at DESC);
