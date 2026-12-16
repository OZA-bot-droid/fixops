package com.fixops.member.service;

import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class MemberAdminQueryService {
    private final JdbcTemplate db;
    public MemberAdminQueryService(JdbcTemplate db) { this.db = db; }

    private void lockOrganization(long org) {
        if(org<=0||db.queryForList("select id from organizations where id=? and status='ACTIVE' for update",org).isEmpty())
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,"ORG_ACCESS_DENIED");
    }

    private static final String SCOPE = """
        with allowed_complexes as (
          select a.complex_id from member_complex_access a
          join organization_members om on om.id=a.organization_member_id
          join complex_managements cm on cm.complex_id=a.complex_id and cm.organization_id=om.organization_id and cm.status='ACTIVE'
          join apartment_complexes c on c.id=a.complex_id and c.verification_status='VERIFIED'
          where om.organization_id=? and om.member_id=? and om.role='ADMIN' and om.status='ACTIVE'
            and a.access_scope='ADMIN' and a.status='ACTIVE'
        ), household_complexes as (
          select ac.complex_id from allowed_complexes ac
          join member_complex_access a on a.complex_id=ac.complex_id
          join organization_members om on om.id=a.organization_member_id
          where om.organization_id=? and om.member_id=? and om.role='ADMIN' and om.status='ACTIVE'
            and a.access_scope='ADMIN' and a.status='ACTIVE'
            and (exists(select 1 from organization_admin_owners own where own.organization_id=om.organization_id and own.owner_member_id=om.member_id)
              or exists(select 1 from organization_member_permissions g where g.organization_member_id=om.id and g.complex_id=ac.complex_id and g.permission_code='HOUSEHOLD_READ'))
        )
        """;

    private Map<String,Object> page(List<Map<String,Object>> rows, int size) {
        return Map.of("items", rows.subList(0, Math.min(size, rows.size())), "hasNext", rows.size()>size);
    }

    @Transactional
    public Map<String,Object> audit(long org, long actor, String operation, int days, int page, int size) {
        lockOrganization(org);
        AdminPermissionPolicy.requireOwner(db,org,actor);
        var rows=db.queryForList(SCOPE + """
            select l.id,l.actor_id,m.display_name as actor_name,l.operation,l.target_type,l.target_id,
              l.before_state,l.after_state,l.occurred_at,
              case
                when l.target_type='membership' and l.operation in
                  ('MEMBER_ROLE_CHANGE','MEMBER_DEACTIVATE','ADMIN_DELEGATION_ACTIVATE','ADMIN_PERMISSION_REPLACE','ADMIN_DELEGATION_REVOKE','ADMIN_OWNER_TRANSFER')
                  then (select tm.display_name from members tm where tm.id::text=l.target_id and tm.account_type='PERSONAL' and not tm.platform_admin
                    and exists(select 1 from organization_members om where om.organization_id=l.organization_id and om.member_id=tm.id))
                when l.target_type='membership' and l.operation in ('JOIN_REQUEST','JOIN_DECISION')
                  then (select tm.display_name from members tm where tm.id::text=l.target_id and tm.account_type='PERSONAL' and not tm.platform_admin
                    and exists(select 1 from join_requests j where j.organization_id=l.organization_id and j.member_id=tm.id))
                when l.target_type='membership' and l.operation in
                  ('INVITATION_CREATE','INVITATION_ACCEPT','ADMIN_INVITATION_CREATE','ADMIN_INVITATION_ACCEPT','ADMIN_INVITATION_REVOKE','ADMIN_INVITATION_SCOPE_CHANGE','ADMIN_INVITATION_PERMISSION_CHANGE')
                  then (select coalesce(nullif(btrim(tm.display_name),''),'초대 대상 이름 미확인') from invitations i
                    left join members tm on tm.id=i.accepted_by and tm.account_type='PERSONAL' and not tm.platform_admin
                    where i.id::text=l.target_id and i.organization_id=l.organization_id)
                when l.target_type='complex' or (l.target_type='household' and l.operation='HOUSEHOLD_GENERATE')
                  then (select c.display_name from apartment_complexes c join allowed_complexes ac on ac.complex_id=c.id where c.id::text=l.target_id limit 1)
                when l.target_type='household'
                  then (select concat_ws(' ',nullif(btrim(h.building_no),''),nullif(btrim(h.unit_no),'')) from household_accounts h
                    join allowed_complexes ac on ac.complex_id=h.complex_id where h.member_id::text=l.target_id and h.organization_id=l.organization_id limit 1)
                when l.target_type='roster_entry'
                  then (select concat_ws(' ',nullif(btrim(e.building_no),''),nullif(btrim(e.unit_no),'')) from roster_entries e
                    join resident_rosters r on r.id=e.roster_id join allowed_complexes ac on ac.complex_id=r.complex_id
                    where e.id::text=l.target_id and r.organization_id=l.organization_id limit 1)
                when l.target_type='roster_import'
                  then (select c.display_name || ' · 명부 반영' from roster_import_jobs j join resident_rosters r on r.id=j.roster_id
                    join allowed_complexes ac on ac.complex_id=r.complex_id join apartment_complexes c on c.id=r.complex_id
                    where j.id::text=l.target_id and j.organization_id=l.organization_id and r.organization_id=l.organization_id limit 1)
                else null
              end as target_name
            from audit_logs l join members m on m.id=l.actor_id
            where l.organization_id=? and (?='' or l.operation=?)
              and (?=0 or l.occurred_at>=now()-make_interval(days => ?))
              and (
                l.target_type='membership'
                or (l.target_type='complex' and exists(select 1 from allowed_complexes c where c.complex_id::text=l.target_id))
                or (l.target_type='roster_entry' and exists(select 1 from roster_entries e join resident_rosters r on r.id=e.roster_id join allowed_complexes c on c.complex_id=r.complex_id where e.id::text=l.target_id and r.organization_id=l.organization_id))
                or (l.target_type='roster_import' and exists(select 1 from roster_import_jobs j join resident_rosters r on r.id=j.roster_id join allowed_complexes c on c.complex_id=r.complex_id where j.id::text=l.target_id and j.organization_id=l.organization_id and r.organization_id=l.organization_id))
                or (l.target_type='household' and l.operation='HOUSEHOLD_GENERATE' and exists(select 1 from allowed_complexes c where c.complex_id::text=l.target_id))
                or (l.target_type='household' and l.operation in ('HOUSEHOLD_ACTIVATION_ISSUE','HOUSEHOLD_ACTIVATE','HOUSEHOLD_RESET','HOUSEHOLD_PASSWORD_RESET_ISSUE','HOUSEHOLD_PASSWORD_RESET_COMPLETE','HOUSEHOLD_PROFILE_READ','HOUSEHOLD_PROFILE_ROSTER_LINK','HOUSEHOLD_PROFILE_MANUAL_LINK','HOUSEHOLD_ROSTER_CANDIDATES_READ') and exists(select 1 from household_accounts h join allowed_complexes c on c.complex_id=h.complex_id where h.member_id::text=l.target_id and h.organization_id=l.organization_id))
              )
            order by l.occurred_at desc,l.id desc limit ? offset ?
            """,org,actor,org,actor,org,operation,operation,days,days,size+1,(long)page*size);
        return page(rows,size);
    }

    @Transactional
    public Map<String,Object> detail(long org,long actor,long member,int page,int size) {
        lockOrganization(org);
        AdminPermissionPolicy.require(db,org,actor,null,"MEMBER_READ");
        var members=db.queryForList(SCOPE+"""
            select om.id as membership_id,om.member_id,om.role,om.status,om.created_at as membership_created_at,
              m.display_name,m.email,m.email_verified,m.account_type
            from organization_members om join members m on m.id=om.member_id
            where om.organization_id=? and om.member_id=?
              and (m.account_type='PERSONAL' or (m.account_type='HOUSEHOLD' and exists(
                select 1 from household_accounts h join household_complexes ac on ac.complex_id=h.complex_id
                where h.member_id=m.id and h.organization_id=om.organization_id)))
            """,org,actor,org,actor,org,member);
        if(members.size()!=1) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"RESOURCE_NOT_FOUND");
        long membership=((Number)members.getFirst().get("membership_id")).longValue();
        var scopes=db.queryForList(SCOPE+"""
            select c.id as complex_id,c.display_name,a.access_scope,a.status
            from member_complex_access a join allowed_complexes ac on ac.complex_id=a.complex_id
            join apartment_complexes c on c.id=a.complex_id
            join organization_members om on om.id=a.organization_member_id
            join members m on m.id=om.member_id
            where a.organization_member_id=? and m.account_type='PERSONAL'
              and om.role in ('ADMIN','TECHNICIAN') and a.access_scope=om.role
            order by c.id limit ? offset ?
            """,org,actor,org,actor,membership,size+1,(long)page*size);
        // Keep the residentUnits envelope for the existing UI, but derive it exclusively from live household occupancy.
        // No roster name, phone, login credential or activation code is returned.
        var units=db.queryForList(SCOPE+"""
            select h.member_id as id,c.display_name,h.building_no,h.unit_no,h.occupancy_status as status
            from household_accounts h join household_complexes ac on ac.complex_id=h.complex_id
            join apartment_complexes c on c.id=h.complex_id
            join members m on m.id=h.member_id and m.account_type='HOUSEHOLD'
            join organization_members om on om.member_id=h.member_id and om.organization_id=h.organization_id
            join household_occupancies ho on ho.member_id=h.member_id and ho.occupancy_version=h.occupancy_version
            where h.organization_id=? and om.id=? and om.role='USER' and om.status='ACTIVE'
              and h.occupancy_status='ACTIVE' and h.occupancy_version>0 and ho.ended_at is null
              and not m.must_change_password and not m.platform_admin
            order by h.member_id limit ? offset ?
            """,org,actor,org,actor,org,membership,size+1,(long)page*size);
        return Map.of("member",members.getFirst(),"complexes",page(scopes,size),"residentUnits",page(units,size));
    }
}
