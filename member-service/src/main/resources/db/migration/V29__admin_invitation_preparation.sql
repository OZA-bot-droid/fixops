-- ADMIN invitation is not an organization membership. V28 activation guard remains intact.
ALTER TABLE invitations DROP CONSTRAINT invitations_role_check;
ALTER TABLE invitations ADD CONSTRAINT invitations_role_check CHECK (role IN ('USER','TECHNICIAN','ADMIN'));
ALTER TABLE invitations ADD COLUMN revoked_at TIMESTAMPTZ;
ALTER TABLE invitations ADD CONSTRAINT ck_admin_invitation_acceptance CHECK (
    role <> 'ADMIN' OR ((accepted_at IS NULL AND accepted_by IS NULL) OR
                        (accepted_at IS NOT NULL AND accepted_by IS NOT NULL))
);
-- Accepted ADMIN invitations remain open for activation until explicitly cancelled.
-- Expired unaccepted invitations are retired under the organization lock before issuance.
CREATE UNIQUE INDEX uq_open_admin_invitation_email ON invitations(organization_id,lower(email))
    WHERE role='ADMIN' AND revoked_at IS NULL;
CREATE UNIQUE INDEX uq_pending_admin_invitation_member ON invitations(accepted_by)
    WHERE role='ADMIN' AND accepted_at IS NOT NULL AND revoked_at IS NULL;
CREATE VIEW organization_admin_invitation_states AS
SELECT id,organization_id,email,created_by,created_at,expires_at,accepted_by,accepted_at,revoked_at,
       CASE WHEN revoked_at IS NOT NULL THEN 'REVOKED'
            WHEN accepted_at IS NOT NULL THEN 'PENDING_ACTIVATION'
            WHEN expires_at<=now() THEN 'EXPIRED' ELSE 'INVITED' END AS status
FROM invitations WHERE role='ADMIN';
