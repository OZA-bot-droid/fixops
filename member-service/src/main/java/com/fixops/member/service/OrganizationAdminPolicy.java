package com.fixops.member.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Internal owner checks. Mutating callers must lock the organization first. */
final class OrganizationAdminPolicy {
    private OrganizationAdminPolicy() {}

    // Ownership protection is independent of email verification and session claims.
    static boolean isOwner(JdbcTemplate db,long org,long member) {
        return Boolean.TRUE.equals(db.queryForObject("""
            select exists(select 1 from organization_admin_owners
              where organization_id=? and owner_member_id=?)
            """,Boolean.class,org,member));
    }

    // Future delegation endpoints must authorize against live DB state, not JWT role alone.
    static void requireOwner(JdbcTemplate db,long org,long actor) {
        if(org<=0||actor<=0||!Boolean.TRUE.equals(db.queryForObject("""
            select exists(select 1 from organization_admin_owners own
              join organizations o on o.id=own.organization_id and o.status='ACTIVE'
              join organization_members om on om.organization_id=own.organization_id
                and om.member_id=own.owner_member_id and om.role='ADMIN' and om.status='ACTIVE'
              join members m on m.id=own.owner_member_id and m.account_type='PERSONAL'
                and m.email_verified and not m.platform_admin
              where own.organization_id=? and own.owner_member_id=?)
            """,Boolean.class,org,actor)))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,"ORG_ACCESS_DENIED");
    }
}
