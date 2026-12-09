-- Extend verification to password reset; invalidate prior direct-entry reset tokens.
ALTER TABLE verification_challenges DROP CONSTRAINT verification_challenges_purpose_check;
ALTER TABLE verification_challenges ADD CONSTRAINT verification_challenges_purpose_check
 CHECK (purpose IN ('EMAIL','PASSWORD_RESET'));
DELETE FROM password_reset_tokens;
