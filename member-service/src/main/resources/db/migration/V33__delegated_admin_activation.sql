-- Keep V28/V31 checks for all unadmitted delegates. Existing owners remain immutable.
ALTER TABLE invitations ADD COLUMN activated_at TIMESTAMPTZ;
ALTER TABLE invitations ADD CONSTRAINT ck_admin_activation_requires_acceptance CHECK (
    activated_at IS NULL OR (role='ADMIN' AND accepted_at IS NOT NULL AND accepted_by IS NOT NULL AND activated_at>=accepted_at)
);
CREATE OR REPLACE VIEW organization_admin_invitation_states AS
SELECT id,organization_id,email,created_by,created_at,expires_at,accepted_by,accepted_at,revoked_at,
       CASE WHEN revoked_at IS NOT NULL THEN 'REVOKED'
            WHEN activated_at IS NOT NULL THEN 'ACTIVE'
            WHEN accepted_at IS NOT NULL THEN 'PENDING_ACTIVATION'
            WHEN expires_at<=now() THEN 'EXPIRED' ELSE 'INVITED' END AS status
FROM invitations WHERE role='ADMIN';
CREATE OR REPLACE FUNCTION guard_initial_organization_admin() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    applicant BIGINT;
    org_status VARCHAR(24);
    owner_id BIGINT;
BEGIN
    IF NEW.role <> 'ADMIN' OR NEW.status <> 'ACTIVE' THEN RETURN NEW; END IF;
    SELECT applicant_id, status INTO applicant, org_status FROM organizations
      WHERE id=NEW.organization_id FOR UPDATE;
    IF NOT FOUND OR org_status NOT IN ('PENDING_APPROVAL','ACTIVE') THEN
        RAISE EXCEPTION 'Invalid organization for ADMIN' USING ERRCODE='23514';
    END IF;
    SELECT owner_member_id INTO owner_id FROM organization_admin_owners WHERE organization_id=NEW.organization_id;
    IF FOUND THEN
        IF owner_id <> NEW.member_id AND NOT EXISTS (
            SELECT 1 FROM invitations i JOIN members m ON m.id=NEW.member_id
            WHERE i.organization_id=NEW.organization_id AND i.role='ADMIN'
              AND i.created_by=owner_id AND i.accepted_by=NEW.member_id
              AND i.accepted_at IS NOT NULL AND i.activated_at IS NOT NULL AND i.revoked_at IS NULL
              AND lower(i.email)=lower(m.email) AND org_status='ACTIVE'
        ) THEN
            RAISE EXCEPTION 'Delegated ADMIN activation is not enabled' USING ERRCODE='23514';
        END IF;
    ELSIF applicant <> NEW.member_id THEN
        RAISE EXCEPTION 'Initial ADMIN must be approved organization applicant' USING ERRCODE='23514';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM members WHERE id=NEW.member_id AND account_type='PERSONAL'
                     AND email_verified AND NOT platform_admin) THEN
        RAISE EXCEPTION 'Organization ADMIN must be an eligible personal account' USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END $$;

-- A real grant requires an admitted, active delegate and the current eligible OWNER.
CREATE OR REPLACE FUNCTION block_effective_admin_permissions() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM organization_members om
      JOIN organizations o ON o.id=om.organization_id AND o.status='ACTIVE'
      JOIN members m ON m.id=om.member_id AND m.account_type='PERSONAL' AND m.email_verified AND NOT m.platform_admin
      JOIN organization_admin_owners own ON own.organization_id=o.id AND own.owner_member_id=NEW.granted_by
      JOIN organization_members adm ON adm.organization_id=o.id AND adm.member_id=own.owner_member_id AND adm.role='ADMIN' AND adm.status='ACTIVE'
      JOIN members u ON u.id=adm.member_id AND u.account_type='PERSONAL' AND u.email_verified AND NOT u.platform_admin
      JOIN invitations i ON i.organization_id=o.id AND i.accepted_by=om.member_id AND i.created_by=own.owner_member_id
        AND i.role='ADMIN' AND i.accepted_at IS NOT NULL AND i.activated_at IS NOT NULL AND i.revoked_at IS NULL AND lower(i.email)=lower(m.email)
      JOIN admin_permission_catalog p ON p.code=NEW.permission_code
      WHERE om.id=NEW.organization_member_id AND om.role='ADMIN' AND om.status='ACTIVE' AND om.member_id<>own.owner_member_id
        AND ((o.kind='FACTORY' AND p.factory_allowed AND NEW.complex_id IS NULL)
          OR (o.kind='BUILDING' AND p.building_scope='ORG' AND NEW.complex_id IS NULL)
          OR (o.kind='BUILDING' AND p.building_scope='COMPLEX' AND NEW.complex_id IS NOT NULL
            AND EXISTS (SELECT 1 FROM member_complex_access a JOIN complex_managements cm ON cm.organization_id=o.id AND cm.complex_id=a.complex_id AND cm.status='ACTIVE'
              JOIN apartment_complexes c ON c.id=a.complex_id AND c.verification_status='VERIFIED'
              JOIN member_complex_access oa ON oa.organization_member_id=adm.id AND oa.complex_id=a.complex_id AND oa.access_scope='ADMIN' AND oa.status='ACTIVE'
              WHERE a.organization_member_id=om.id AND a.complex_id=NEW.complex_id AND a.access_scope='ADMIN' AND a.status='ACTIVE')))) THEN
        RAISE EXCEPTION 'Invalid effective delegated permission' USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END $$;
-- An activation marker alone cannot commit without the exact prepared grants and scopes.
CREATE FUNCTION verify_delegate_activation_commit() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE mid BIGINT;
BEGIN
    IF OLD.activated_at IS NOT NULL OR NEW.activated_at IS NULL THEN RETURN NEW; END IF;
    SELECT om.id INTO mid FROM organization_members om WHERE om.organization_id=NEW.organization_id
      AND om.member_id=NEW.accepted_by AND om.role='ADMIN' AND om.status='ACTIVE';
    IF mid IS NULL OR NOT EXISTS(SELECT 1 FROM admin_invitation_permissions WHERE invitation_id=NEW.id)
       OR EXISTS ((SELECT complex_id,permission_code FROM admin_invitation_permissions WHERE invitation_id=NEW.id)
                  EXCEPT (SELECT complex_id,permission_code FROM organization_member_permissions WHERE organization_member_id=mid))
       OR EXISTS ((SELECT complex_id,permission_code FROM organization_member_permissions WHERE organization_member_id=mid)
                  EXCEPT (SELECT complex_id,permission_code FROM admin_invitation_permissions WHERE invitation_id=NEW.id))
       OR EXISTS ((SELECT complex_id FROM admin_invitation_complex_scopes WHERE invitation_id=NEW.id)
                  EXCEPT (SELECT complex_id FROM member_complex_access WHERE organization_member_id=mid AND access_scope='ADMIN' AND status='ACTIVE'))
       OR EXISTS ((SELECT complex_id FROM member_complex_access WHERE organization_member_id=mid AND access_scope='ADMIN' AND status='ACTIVE')
                  EXCEPT (SELECT complex_id FROM admin_invitation_complex_scopes WHERE invitation_id=NEW.id)) THEN
        RAISE EXCEPTION 'Incomplete delegated ADMIN activation' USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END $$;
CREATE CONSTRAINT TRIGGER trg_delegate_activation_commit AFTER UPDATE ON invitations
    DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION verify_delegate_activation_commit();
