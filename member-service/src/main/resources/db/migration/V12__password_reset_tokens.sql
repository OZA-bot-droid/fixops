CREATE TABLE password_reset_tokens (
    member_id BIGINT PRIMARY KEY REFERENCES members(id) ON DELETE CASCADE,
    token_hash VARCHAR(64) NOT NULL UNIQUE,
    password_fingerprint VARCHAR(64) NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL
);
