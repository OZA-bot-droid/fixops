-- Preserve historical inactive memberships. Never choose an organization on behalf of a user.
DO $$
BEGIN
    IF EXISTS (SELECT member_id FROM organization_members WHERE status='ACTIVE' GROUP BY member_id HAVING count(*) > 1) THEN
        RAISE EXCEPTION 'MULTIPLE_ACTIVE_ORGANIZATIONS_EXIST';
    END IF;
END $$;
CREATE UNIQUE INDEX uq_member_single_active_org ON organization_members(member_id) WHERE status='ACTIVE';
