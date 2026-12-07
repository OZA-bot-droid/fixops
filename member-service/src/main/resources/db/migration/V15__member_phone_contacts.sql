ALTER TABLE verification_challenges DROP CONSTRAINT verification_challenges_purpose_check;
ALTER TABLE verification_challenges ADD CONSTRAINT verification_challenges_purpose_check CHECK (purpose IN ('EMAIL','RESIDENT','PASSWORD_RESET','MEMBER_PHONE','MEMBER_PHONE_DEMO'));
CREATE TABLE member_phone_contacts (
 member_id BIGINT PRIMARY KEY REFERENCES members(id) ON DELETE CASCADE,
 phone_lookup_hmac VARCHAR(64) NOT NULL,
 phone_last4 VARCHAR(4) NOT NULL CHECK(phone_last4 ~ '^[0-9]{4}$'),
 verification_mode VARCHAR(8) NOT NULL CHECK(verification_mode IN ('SMS','DEMO')),
 verified_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 UNIQUE (phone_lookup_hmac, verification_mode)
);
