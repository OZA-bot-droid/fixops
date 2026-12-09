-- A household login belongs to a unit; personal information belongs to one occupancy.
-- No profile row means no personal information has been registered.
CREATE TABLE household_occupancy_profiles (
    member_id BIGINT NOT NULL,
    occupancy_version BIGINT NOT NULL CHECK (occupancy_version > 0),
    profile_source VARCHAR(12) NOT NULL CHECK (profile_source IN ('ROSTER','MANUAL')),
    roster_entry_id BIGINT REFERENCES roster_entries(id),
    name_ciphertext TEXT CHECK (name_ciphertext IS NULL OR length(btrim(name_ciphertext)) BETWEEN 1 AND 4096),
    contact_ciphertext TEXT CHECK (contact_ciphertext IS NULL OR length(btrim(contact_ciphertext)) BETWEEN 1 AND 4096),
    created_by BIGINT NOT NULL REFERENCES members(id),
    updated_by BIGINT NOT NULL REFERENCES members(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (member_id, occupancy_version),
    FOREIGN KEY (member_id, occupancy_version)
        REFERENCES household_occupancies(member_id, occupancy_version),
    CHECK (name_ciphertext IS NOT NULL OR contact_ciphertext IS NOT NULL),
    CHECK ((profile_source='ROSTER' AND roster_entry_id IS NOT NULL
               AND name_ciphertext IS NOT NULL AND contact_ciphertext IS NOT NULL)
        OR (profile_source='MANUAL' AND roster_entry_id IS NULL)),
    CHECK (updated_at >= created_at)
);
CREATE INDEX idx_household_profile_roster_entry ON household_occupancy_profiles(roster_entry_id)
    WHERE roster_entry_id IS NOT NULL;

-- Defense in depth. The application must still authorize the acting administrator,
-- serialize writes with roster edits (organization -> complex -> member -> household),
-- and encrypt the snapshot with occupancy- and field-bound authenticated encryption.
CREATE FUNCTION guard_household_occupancy_profile() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    home household_accounts%ROWTYPE;
BEGIN
    IF TG_OP='UPDATE' THEN
        IF OLD.member_id IS DISTINCT FROM NEW.member_id
           OR OLD.occupancy_version IS DISTINCT FROM NEW.occupancy_version
           OR OLD.created_at IS DISTINCT FROM NEW.created_at
           OR OLD.created_by IS DISTINCT FROM NEW.created_by THEN
            RAISE EXCEPTION 'Occupancy profile identity is immutable' USING ERRCODE='23514';
        END IF;
    END IF;

    -- Serialize profile creation/update with the occupancy-ending UPDATE.
    PERFORM 1 FROM household_occupancies ho
      WHERE ho.member_id=NEW.member_id AND ho.occupancy_version=NEW.occupancy_version
        AND ho.ended_at IS NULL FOR UPDATE;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Occupancy profile requires an open occupancy' USING ERRCODE='23514';
    END IF;

    SELECT h.* INTO home FROM household_accounts h
      WHERE h.member_id=NEW.member_id AND h.occupancy_version=NEW.occupancy_version
        AND h.occupancy_status IN ('PENDING_ACTIVATION','ACTIVE');
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Occupancy profile requires the current occupancy' USING ERRCODE='23514';
    END IF;

    IF NEW.profile_source='ROSTER' AND NOT EXISTS (
        SELECT 1 FROM roster_entries e JOIN resident_rosters r ON r.id=e.roster_id
        WHERE e.id=NEW.roster_entry_id AND e.status='ACTIVE' AND r.status='ACTIVE'
          AND r.organization_id=home.organization_id AND r.complex_id=home.complex_id
          AND e.building_no=home.building_no AND e.unit_no=home.unit_no
          AND (e.location_id IS NULL OR e.location_id=home.location_id)
    ) THEN
        RAISE EXCEPTION 'Roster entry does not match current household scope' USING ERRCODE='23514';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER trg_household_occupancy_profile_guard
    BEFORE INSERT OR UPDATE ON household_occupancy_profiles
    FOR EACH ROW EXECUTE FUNCTION guard_household_occupancy_profile();

-- Retain the non-PII occupancy history, but remove its personal snapshot on reset.
-- Existing lifecycle reset already sets ended_at in the same transaction.
CREATE FUNCTION purge_ended_household_occupancy_profile() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    DELETE FROM household_occupancy_profiles
      WHERE member_id=NEW.member_id AND occupancy_version=NEW.occupancy_version;
    RETURN NEW;
END;
$$;
CREATE TRIGGER trg_household_occupancy_profile_purge
    AFTER UPDATE OF ended_at ON household_occupancies
    FOR EACH ROW WHEN (NEW.ended_at IS NOT NULL AND OLD.ended_at IS DISTINCT FROM NEW.ended_at)
    EXECUTE FUNCTION purge_ended_household_occupancy_profile();
