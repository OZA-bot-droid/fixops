package com.fixops.member.service;

import java.util.HashSet;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Live authorization; invitation proposals are never effective grants.
 * Mutating callers must hold the organization lock, then relevant complex locks,
 * throughout the protected transaction. No JWT-only or cached grant decisions.
 */
public final class AdminPermissionPolicy {
    private AdminPermissionPolicy() {}

    // Catalog determines the scope. null is organization scope, never a wildcard.
    static final String CHECK = """
        select exists (
          select 1 from organization_members om
          join organizations o on o.id=om.organization_id and o.status='ACTIVE'
          join members m on m.id=om.member_id and m.account_type='PERSONAL'
            and m.email_verified and not m.platform_admin
          join admin_permission_catalog p on p.code=?
          cross join (select cast(? as bigint) as complex_id) requested
          where om.organization_id=? and om.member_id=? and om.role='ADMIN' and om.status='ACTIVE'
            and ((o.kind='FACTORY' and p.factory_allowed and requested.complex_id is null)
              or (o.kind='BUILDING' and p.building_scope='ORG' and requested.complex_id is null)
              or (o.kind='BUILDING' and p.building_scope='COMPLEX' and requested.complex_id is not null
                and exists (select 1 from member_complex_access a
                  join complex_managements cm on cm.organization_id=o.id and cm.complex_id=a.complex_id and cm.status='ACTIVE'
                  join apartment_complexes c on c.id=a.complex_id and c.verification_status='VERIFIED'
                  where a.organization_member_id=om.id and a.complex_id=requested.complex_id
                    and a.access_scope='ADMIN' and a.status='ACTIVE')))
            and (exists (select 1 from organization_admin_owners own
                  where own.organization_id=o.id and own.owner_member_id=om.member_id)
              or exists (select 1 from organization_member_permissions g
                  where g.organization_member_id=om.id and g.permission_code=p.code
                    and g.complex_id is not distinct from requested.complex_id))
        )
        """;

    public static void require(JdbcTemplate db,long org,long actor,Long complex,String... permissions) {
        if(org<=0||actor<=0||(complex!=null&&complex<=0)||permissions==null||permissions.length==0)
            throw denied();
        // Validate every code before making any query. Unknown catalog entries fail closed.
        for(String code:permissions)
            if(code==null||!code.matches("[A-Z][A-Z0-9_]{0,63}"))throw denied();
        for(String code:permissions)
            if(!Boolean.TRUE.equals(db.queryForObject(CHECK,Boolean.class,code,complex,org,actor)))throw denied();
    }

    // One statement and one snapshot for all requested permissions. No invitation data.
    // The caller supplies an exact scope; mixed ORG/COMPLEX requests fail closed.
    static final String BATCH_CHECK = """
        with requested as (
          select unnest(string_to_array(?, ',')) as code, cast(? as bigint) as complex_id
        ), actor as (
          select om.id as membership_id,o.kind,
            exists(select 1 from organization_admin_owners own
              where own.organization_id=o.id and own.owner_member_id=om.member_id) as is_owner
          from organization_members om
          join organizations o on o.id=om.organization_id and o.status='ACTIVE'
          join members m on m.id=om.member_id and m.account_type='PERSONAL'
            and m.email_verified and not m.platform_admin
          where om.organization_id=? and om.member_id=? and om.role='ADMIN' and om.status='ACTIVE'
        )
        select a.membership_id,a.kind,a.is_owner from actor a
        where exists(select 1 from requested)
          and not exists (
            select 1 from requested r left join admin_permission_catalog p on p.code=r.code
            where p.code is null or (
              ((a.kind='FACTORY' and p.factory_allowed and r.complex_id is null)
                or (a.kind='BUILDING' and p.building_scope='ORG' and r.complex_id is null)
                or (a.kind='BUILDING' and p.building_scope='COMPLEX' and r.complex_id is not null
                  and exists(select 1 from member_complex_access ca
                    join organization_members om on om.id=ca.organization_member_id
                    join complex_managements cm on cm.complex_id=ca.complex_id and cm.organization_id=om.organization_id and cm.status='ACTIVE'
                    join apartment_complexes c on c.id=ca.complex_id and c.verification_status='VERIFIED'
                    where ca.organization_member_id=a.membership_id and ca.complex_id=r.complex_id
                      and ca.access_scope='ADMIN' and ca.status='ACTIVE')))
              and (a.is_owner or exists(select 1 from organization_member_permissions g
                where g.organization_member_id=a.membership_id and g.permission_code=p.code
                  and g.complex_id is not distinct from r.complex_id))
            ) is not true
          )
        """;

    public record Decision(long membershipId,String organizationKind,String adminKind) {}

    public static Decision requireBatch(JdbcTemplate db,long org,long actor,Long complex,List<String> permissions) {
        if(org<=0||actor<=0||(complex!=null&&complex<=0)||permissions==null||permissions.isEmpty()||permissions.size()>16)
            throw denied();
        var seen=new HashSet<String>();
        for(String code:permissions)
            if(code==null||!code.matches("[A-Z][A-Z0-9_]{0,63}")||!seen.add(code))throw denied();
        var rows=db.queryForList(BATCH_CHECK,String.join(",",permissions),complex,org,actor);
        if(rows.size()!=1)throw denied();
        var row=rows.getFirst();
        if(!(row.get("membership_id") instanceof Number id)||id.longValue()<=0
            ||!(row.get("kind") instanceof String kind)||!java.util.Set.of("BUILDING","FACTORY").contains(kind)
            ||!(row.get("is_owner") instanceof Boolean owner))throw denied();
        return new Decision(id.longValue(),kind,owner?"OWNER":"DELEGATED");
    }

    public static void requireOwner(JdbcTemplate db,long org,long actor) {
        OrganizationAdminPolicy.requireOwner(db,org,actor);
    }

    private static ResponseStatusException denied(){
        return new ResponseStatusException(HttpStatus.FORBIDDEN,"ORG_ACCESS_DENIED");
    }
}
