-- Scope preparation only. V28 continues to block active delegated ADMIN membership.
ALTER TABLE invitations ADD COLUMN scope_version BIGINT NOT NULL DEFAULT 0 CHECK(scope_version>=0);
CREATE TABLE admin_invitation_complex_scopes (
    invitation_id BIGINT NOT NULL REFERENCES invitations(id) ON DELETE CASCADE,
    complex_id BIGINT NOT NULL REFERENCES apartment_complexes(id),
    PRIMARY KEY(invitation_id,complex_id)
);
CREATE INDEX idx_admin_invitation_scope_complex ON admin_invitation_complex_scopes(complex_id);
-- Scope is a proposal, never an effective member_complex_access grant.
CREATE FUNCTION guard_admin_invitation_complex_scope() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM invitations i
        JOIN organizations o ON o.id=i.organization_id AND o.kind='BUILDING' AND o.status='ACTIVE'
        JOIN organization_admin_owners own ON own.organization_id=o.id AND own.owner_member_id=i.created_by
        JOIN organization_members om ON om.organization_id=o.id AND om.member_id=own.owner_member_id
            AND om.role='ADMIN' AND om.status='ACTIVE'
        JOIN member_complex_access a ON a.organization_member_id=om.id AND a.complex_id=NEW.complex_id
            AND a.access_scope='ADMIN' AND a.status='ACTIVE'
        JOIN complex_managements cm ON cm.organization_id=o.id AND cm.complex_id=a.complex_id AND cm.status='ACTIVE'
        JOIN apartment_complexes c ON c.id=a.complex_id AND c.verification_status='VERIFIED'
        WHERE i.id=NEW.invitation_id AND i.role='ADMIN' AND i.revoked_at IS NULL
            AND (i.accepted_at IS NOT NULL OR i.expires_at>now())) THEN
        RAISE EXCEPTION 'Invalid administrator invitation complex scope' USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER trg_admin_invitation_complex_scope_guard BEFORE INSERT OR UPDATE ON admin_invitation_complex_scopes
    FOR EACH ROW EXECUTE FUNCTION guard_admin_invitation_complex_scope();
