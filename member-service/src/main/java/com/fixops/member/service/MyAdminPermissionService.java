package com.fixops.member.service;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Effective self-only grants in a single database statement; never invitation proposals. */
@Service
public class MyAdminPermissionService {
    private final JdbcTemplate db;
    public MyAdminPermissionService(JdbcTemplate db){this.db=db;}

    static final String SQL="""
        with actor as (
            select om.id as membership_id,o.id as organization_id,o.kind,
                exists(select 1 from organization_admin_owners own
                    where own.organization_id=o.id and own.owner_member_id=om.member_id) as is_owner
            from organization_members om
            join organizations o on o.id=om.organization_id and o.status='ACTIVE'
            join members m on m.id=om.member_id and m.account_type='PERSONAL'
                and m.email_verified and not m.platform_admin
            where om.organization_id=? and om.member_id=? and om.role='ADMIN' and om.status='ACTIVE'
        ), scopes as (
            select a.membership_id, cast(null as bigint) as complex_id from actor a
            union
            select a.membership_id,ca.complex_id from actor a
            join member_complex_access ca on ca.organization_member_id=a.membership_id
                and ca.access_scope='ADMIN' and ca.status='ACTIVE'
            join complex_managements cm on cm.organization_id=a.organization_id
                and cm.complex_id=ca.complex_id and cm.status='ACTIVE'
            join apartment_complexes c on c.id=ca.complex_id and c.verification_status='VERIFIED'
            where a.kind='BUILDING'
        ), effective as (
            select a.membership_id,s.complex_id,p.code from actor a
            join scopes s on s.membership_id=a.membership_id
            cross join admin_permission_catalog p
            where ((a.kind='FACTORY' and p.factory_allowed and s.complex_id is null)
                or (a.kind='BUILDING' and p.building_scope='ORG' and s.complex_id is null)
                or (a.kind='BUILDING' and p.building_scope='COMPLEX' and s.complex_id is not null))
            and (a.is_owner or exists(select 1 from organization_member_permissions g
                where g.organization_member_id=a.membership_id and g.permission_code=p.code
                and g.complex_id is not distinct from s.complex_id))
        )
        select a.membership_id,a.organization_id,a.kind,a.is_owner,e.complex_id,e.code
        from actor a left join effective e on e.membership_id=a.membership_id
        order by e.complex_id nulls first,e.code
        """;
    public record Grant(String complexId,String code){}
    public record Snapshot(String organizationId,String membershipId,String organizationKind,String adminKind,List<Grant> permissions){}
    public Snapshot read(long org,long actor){
        if(org<=0||actor<=0)throw denied();
        return snapshot(db.queryForList(SQL,org,actor),org);
    }
    static Snapshot snapshot(List<Map<String,Object>> rows,long org){
        if(rows.isEmpty())throw denied();
        var first=rows.getFirst();
        if(!(first.get("membership_id") instanceof Number id)||id.longValue()<=0
            ||!(first.get("organization_id") instanceof Number o)||o.longValue()!=org
            ||!(first.get("kind") instanceof String kind)||!Set.of("BUILDING","FACTORY").contains(kind)
            ||!(first.get("is_owner") instanceof Boolean owner))throw denied();
        List<Grant> grants=new ArrayList<>();
        for(var row:rows){
            if(!Objects.equals(id,row.get("membership_id"))||!Objects.equals(o,row.get("organization_id"))
                ||!Objects.equals(kind,row.get("kind"))||!Objects.equals(owner,row.get("is_owner")))throw denied();
            if(row.get("code")==null){if(rows.size()!=1||row.get("complex_id")!=null)throw denied();continue;}
            if(!(row.get("code") instanceof String code)||!code.matches("[A-Z][A-Z0-9_]{0,63}"))throw denied();
            Object complex=row.get("complex_id");
            if(complex!=null&&(!(complex instanceof Number n)||n.longValue()<=0||!"BUILDING".equals(kind)))throw denied();
            grants.add(new Grant(complex==null?null:complex.toString(),code));
        }
        return new Snapshot(Long.toString(org),id.toString(),kind,owner?"OWNER":"DELEGATED",List.copyOf(grants));
    }
    private static ResponseStatusException denied(){return new ResponseStatusException(HttpStatus.FORBIDDEN,"ORG_ACCESS_DENIED");}
}
