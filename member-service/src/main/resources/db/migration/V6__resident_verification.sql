CREATE TABLE verification_challenges (
 id UUID PRIMARY KEY,
 member_id BIGINT NOT NULL REFERENCES members(id),
 purpose VARCHAR(20) NOT NULL CHECK(purpose IN ('EMAIL')),
 destination_key VARCHAR(64) NOT NULL,
 code_hash VARCHAR(64) NOT NULL,
 attempts INT NOT NULL DEFAULT 0 CHECK(attempts BETWEEN 0 AND 5),
 created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 expires_at TIMESTAMPTZ NOT NULL,
 consumed_at TIMESTAMPTZ
);
CREATE INDEX idx_verification_member ON verification_challenges(member_id,purpose,created_at DESC);
CREATE INDEX idx_verification_destination ON verification_challenges(destination_key,purpose,created_at DESC);
