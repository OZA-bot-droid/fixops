-- Preserve applied V6 and V13. Invalidate previous direct-entry reset tokens.
ALTER TABLE verification_challenges DROP CONSTRAINT verification_challenges_purpose_check;
ALTER TABLE verification_challenges ADD CONSTRAINT verification_challenges_purpose_check
 CHECK (purpose IN ('EMAIL','RESIDENT','PASSWORD_RESET'));
DELETE FROM password_reset_tokens;
