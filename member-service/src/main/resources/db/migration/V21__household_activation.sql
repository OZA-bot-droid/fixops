CREATE TABLE household_activation_codes (
 member_id BIGINT PRIMARY KEY REFERENCES household_accounts(member_id),
 occupancy_version BIGINT NOT NULL,
 code_hash VARCHAR(64) NOT NULL UNIQUE,
 expires_at TIMESTAMPTZ NOT NULL,
 consumed_at TIMESTAMPTZ,
 issued_by BIGINT NOT NULL REFERENCES members(id),
 issued_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 FOREIGN KEY (member_id, occupancy_version) REFERENCES household_occupancies(member_id, occupancy_version)
);
ALTER TABLE household_accounts ADD COLUMN building_no VARCHAR(40), ADD COLUMN unit_no VARCHAR(40);
