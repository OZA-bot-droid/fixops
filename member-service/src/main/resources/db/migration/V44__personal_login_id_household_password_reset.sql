-- Forward-only migration. Existing email-only personal accounts remain valid.
ALTER TABLE members DROP CONSTRAINT chk_member_account_identity;
ALTER TABLE members ADD CONSTRAINT chk_member_account_identity CHECK (
    (account_type = 'PERSONAL' AND email IS NOT NULL AND
      (login_id IS NULL OR (login_id ~ '^[a-z0-9][a-z0-9_-]{3,29}$' AND login_id NOT LIKE 'hh-%')))
    OR
    (account_type = 'HOUSEHOLD' AND email IS NULL AND NOT email_verified
      AND NOT platform_admin AND login_id IS NOT NULL
      AND login_id ~ '^hh-[a-z0-9][a-z0-9-]{2,95}$')
);
-- Existing global uq_member_login_id remains effective.
CREATE TABLE household_password_reset_codes (
    member_id BIGINT PRIMARY KEY,
    occupancy_version BIGINT NOT NULL CHECK (occupancy_version > 0),
    code_hash VARCHAR(64) NOT NULL CHECK (code_hash ~ '^[a-f0-9]{64}$'),
    issued_by BIGINT NOT NULL REFERENCES members(id),
    issued_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    expires_at TIMESTAMPTZ NOT NULL,
    consumed_at TIMESTAMPTZ,
    attempts INTEGER NOT NULL DEFAULT 0 CHECK (attempts BETWEEN 0 AND 5),
    reason VARCHAR(200) NOT NULL,
    FOREIGN KEY (member_id,occupancy_version) REFERENCES household_occupancies(member_id,occupancy_version),
    CHECK (expires_at > issued_at)
);
INSERT INTO admin_permission_catalog(code,display_name,building_scope,factory_allowed)
VALUES ('HOUSEHOLD_PASSWORD_RESET','세대 비밀번호 초기화','COMPLEX',false);
INSERT INTO admin_permission_bundle_items(bundle_code,permission_code)
VALUES ('HOUSEHOLD','HOUSEHOLD_PASSWORD_RESET');
-- No grants are inserted into organization_member_permissions.
