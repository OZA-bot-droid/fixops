-- Phase 6.7.5a: one representative ADMIN per active organization.
-- Fresh installation only; no implicit owner selection for existing organizations.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM organizations WHERE status='ACTIVE')
       OR EXISTS (SELECT 1 FROM organization_members WHERE role='ADMIN' AND status='ACTIVE') THEN
        RAISE EXCEPTION 'V28 requires fresh organization data; existing owners must not be inferred';
    END IF;
END $$;

ALTER TABLE organization_members ADD CONSTRAINT uq_membership_org_member_role_status
    UNIQUE (organization_id, member_id, role, status);

CREATE TABLE organization_admin_owners (
    organization_id BIGINT PRIMARY KEY REFERENCES organizations(id),
    owner_member_id BIGINT NOT NULL REFERENCES members(id),
    owner_role VARCHAR(20) NOT NULL DEFAULT 'ADMIN' CHECK (owner_role='ADMIN'),
    owner_status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE' CHECK (owner_status='ACTIVE'),
    assigned_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT fk_org_owner_active_admin FOREIGN KEY (organization_id, owner_member_id, owner_role, owner_status)
        REFERENCES organization_members(organization_id, member_id, role, status)
);

-- The existing organization approval flow inserts the initial applicant's ADMIN
-- membership (possibly before Hibernate flushes the organization status update).
-- Until granular authorization is enforced everywhere, deny any second active ADMIN.
CREATE FUNCTION guard_initial_organization_admin() RETURNS trigger LANGUAGE plpgsql AS $$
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
        IF owner_id <> NEW.member_id THEN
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
CREATE TRIGGER trg_initial_organization_admin_guard
    BEFORE INSERT OR UPDATE OF role,status,organization_id,member_id ON organization_members
    FOR EACH ROW EXECUTE FUNCTION guard_initial_organization_admin();

CREATE FUNCTION bootstrap_organization_admin_owner() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.role='ADMIN' AND NEW.status='ACTIVE' THEN
        INSERT INTO organization_admin_owners(organization_id,owner_member_id)
          VALUES(NEW.organization_id,NEW.member_id)
          ON CONFLICT(organization_id) DO NOTHING;
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER trg_organization_admin_owner_bootstrap
    AFTER INSERT OR UPDATE OF role,status,organization_id,member_id ON organization_members
    FOR EACH ROW EXECUTE FUNCTION bootstrap_organization_admin_owner();

-- In this phase ownership is immutable. A later explicit transfer transaction
-- will replace this protection, never delete/recreate an owner as an ordinary role edit.
CREATE FUNCTION protect_organization_admin_owner() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'Owner transfer is not enabled' USING ERRCODE='23514';
END $$;
CREATE TRIGGER trg_organization_admin_owner_protect
    BEFORE UPDATE OR DELETE ON organization_admin_owners
    FOR EACH ROW EXECUTE FUNCTION protect_organization_admin_owner();

-- Deferred because approval may flush organization and membership in either order.
CREATE FUNCTION require_active_organization_owner() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF EXISTS (SELECT 1 FROM organizations WHERE id=NEW.id AND status='ACTIVE')
       AND NOT EXISTS (SELECT 1 FROM organization_admin_owners WHERE organization_id=NEW.id) THEN
        RAISE EXCEPTION 'Active organization requires one representative ADMIN' USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END $$;
CREATE CONSTRAINT TRIGGER trg_active_organization_requires_owner
    AFTER INSERT OR UPDATE ON organizations DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION require_active_organization_owner();

-- Internal read model only. DELEGATED is reserved for future activation; this
-- migration deliberately prevents delegated members from becoming active ADMINs.
CREATE VIEW organization_admin_authorities AS
SELECT om.organization_id, om.member_id, om.id AS membership_id,
       CASE WHEN own.owner_member_id=om.member_id THEN 'OWNER' ELSE 'DELEGATED' END AS admin_kind,
       om.status AS membership_status
FROM organization_members om
LEFT JOIN organization_admin_owners own ON own.organization_id=om.organization_id
WHERE om.role='ADMIN';
