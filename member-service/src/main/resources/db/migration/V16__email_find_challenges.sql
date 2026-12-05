CREATE TABLE email_find_challenges (
 id UUID PRIMARY KEY,
 phone_lookup_hmac VARCHAR(64) NOT NULL,
 verification_mode VARCHAR(8) NOT NULL CHECK(verification_mode IN ('SMS','DEMO')),
 code_hash VARCHAR(64) NOT NULL,
 attempts INT NOT NULL DEFAULT 0 CHECK(attempts BETWEEN 0 AND 5),
 created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 expires_at TIMESTAMPTZ NOT NULL,
 consumed_at TIMESTAMPTZ,
 CHECK(expires_at > created_at)
);
CREATE INDEX idx_email_find_phone ON email_find_challenges(phone_lookup_hmac, verification_mode, created_at);
CREATE INDEX idx_email_find_expiry ON email_find_challenges(expires_at);
