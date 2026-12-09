-- PERSONAL uses the existing email login. HOUSEHOLD has its own non-email login ID.
ALTER TABLE members
    ALTER COLUMN email DROP NOT NULL,
    ADD COLUMN account_type VARCHAR(16) NOT NULL DEFAULT 'PERSONAL',
    ADD COLUMN login_id VARCHAR(100),
    ADD COLUMN must_change_password BOOLEAN NOT NULL DEFAULT FALSE,
    ADD CONSTRAINT uq_member_login_id UNIQUE (login_id),
    ADD CONSTRAINT uq_member_id_account_type UNIQUE (id, account_type),
    ADD CONSTRAINT chk_member_account_identity CHECK (
        (account_type = 'PERSONAL' AND email IS NOT NULL AND login_id IS NULL)
        OR
        (account_type = 'HOUSEHOLD' AND email IS NULL AND NOT email_verified
         AND NOT platform_admin AND login_id IS NOT NULL
         AND login_id ~ '^hh-[a-z0-9][a-z0-9-]{2,95}$')
    );

-- Preserve the existing organization_members API and constrain household membership to USER.
ALTER TABLE organization_members
    ADD CONSTRAINT uq_membership_org_member_role UNIQUE (organization_id, member_id, role);

CREATE TABLE household_accounts (
    member_id BIGINT PRIMARY KEY,
    account_type VARCHAR(16) NOT NULL DEFAULT 'HOUSEHOLD' CHECK (account_type = 'HOUSEHOLD'),
    organization_id BIGINT NOT NULL REFERENCES organizations(id),
    membership_role VARCHAR(20) NOT NULL DEFAULT 'USER' CHECK (membership_role = 'USER'),
    complex_id BIGINT NOT NULL REFERENCES apartment_complexes(id),
    location_id BIGINT NOT NULL UNIQUE CHECK (location_id > 0),
    occupancy_status VARCHAR(24) NOT NULL DEFAULT 'VACANT'
        CHECK (occupancy_status IN ('VACANT', 'PENDING_ACTIVATION', 'ACTIVE')),
    occupancy_version BIGINT NOT NULL DEFAULT 0 CHECK (occupancy_version >= 0),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    last_reset_at TIMESTAMPTZ,
    CONSTRAINT fk_household_member_type FOREIGN KEY (member_id, account_type)
        REFERENCES members(id, account_type),
    CONSTRAINT fk_household_membership FOREIGN KEY (organization_id, member_id, membership_role)
        REFERENCES organization_members(organization_id, member_id, role),
    CHECK (occupancy_status = 'VACANT' OR occupancy_version > 0)
);
CREATE INDEX idx_household_scope ON household_accounts(organization_id, complex_id);

-- Version is stable for one occupancy period; previous periods are not overwritten.
CREATE TABLE household_occupancies (
    member_id BIGINT NOT NULL REFERENCES household_accounts(member_id),
    occupancy_version BIGINT NOT NULL CHECK (occupancy_version > 0),
    started_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    ended_at TIMESTAMPTZ,
    PRIMARY KEY (member_id, occupancy_version),
    CHECK (ended_at IS NULL OR ended_at >= started_at)
);
CREATE UNIQUE INDEX uq_household_open_occupancy ON household_occupancies(member_id)
    WHERE ended_at IS NULL;
