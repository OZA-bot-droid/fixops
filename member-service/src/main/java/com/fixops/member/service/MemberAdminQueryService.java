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

    private void requireAdmin(long org, long actor) {
        // Same organization lock ordering as MembershipService and ComplexService.
        if (db.queryForList("select id from organizations where id=? and status='ACTIVE' for update", org).isEmpty()
            || !Boolean.TRUE.equals(db.queryForObject("""
                select exists(select 1 from organization_members om join members m on m.id=om.member_id
                  where om.organization_id=? and om.member_id=? and om.status='ACTIVE' and om.role='ADMIN'
                  and m.email_verified=true and m.platform_admin=false)
                """, Boolean.class, org, actor)))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "ORG_ACCESS_DENIED");
    }

    private static final String SCOPE = """
        with allowed_complexes as (
          select a.complex_id from member_complex_access a
          join organization_members om on om.id=a.organization_member_id
          join complex_managements cm on cm.complex_id=a.complex_id and cm.organization_id=om.organization_id and cm.status='ACTIVE'
          join apartment_complexes c on c.id=a.complex_id and c.verification_status='VERIFIED'
          where om.organization_id=? and om.member_id=? and om.role='ADMIN' and om.status='ACTIVE'
            and a.access_scope='ADMIN' and a.status='ACTIVE'
        )
        """;

    private Map<String,Object> page(List<Map<String,Object>> rows, int size) {
        return Map.of("items", rows.subList(0, Math.min(size, rows.size())), "hasNext", rows.size()>size);
    }

    @Transactional
    public Map<String,Object> audit(long org, long actor, String operation, int days, int page, int size) {
        requireAdmin(org, actor);
        var rows=db.queryForList(SCOPE + """
            select l.id,l.actor_id,m.display_name as actor_name,l.operation,l.target_type,l.target_id,
              l.before_state,l.after_state,l.occurred_at
            from audit_logs l join members m on m.id=l.actor_id
            where l.organization_id=? and (?='' or l.operation=?)
              and (?=0 or l.occurred_at>=now()-make_interval(days => ?))
              and (
                l.target_type='membership'
                or (l.target_type='complex' and exists(select 1 from allowed_complexes c where c.complex_id::text=l.target_id))
                or (l.target_type='resident_enrollment' and exists(select 1 from resident_enrollments e join allowed_complexes c on c.complex_id=e.complex_id where e.id::text=l.target_id and e.organization_id=l.organization_id))
                or (l.target_type='resident_registration_code' and exists(select 1 from resident_registration_codes r join allowed_complexes c on c.complex_id=r.complex_id where r.id::text=l.target_id and r.organization_id=l.organization_id))
                or (l.target_type='roster_import' and exists(select 1 from roster_import_jobs j join resident_rosters r on r.id=j.roster_id join allowed_complexes c on c.complex_id=r.complex_id where j.id::text=l.target_id and j.organization_id=l.organization_id and r.organization_id=l.organization_id))
              )
            order by l.occurred_at desc,l.id desc limit ? offset ?
            """,org,actor,org,operation,operation,days,days,size+1,(long)page*size);
        return page(rows,size);
    }

    @Transactional
    public Map<String,Object> detail(long org,long actor,long member,int page,int size) {
        requireAdmin(org,actor);
        var members=db.queryForList("""
            select om.id as membership_id,om.member_id,om.role,om.status,om.created_at as membership_created_at,
              m.display_name,m.email,m.email_verified
            from organization_members om join members m on m.id=om.member_id
            where om.organization_id=? and om.member_id=?
            """,org,member);
        if(members.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"RESOURCE_NOT_FOUND");
        long membership=((Number)members.getFirst().get("membership_id")).longValue();
        var scopes=db.queryForList(SCOPE+"""
            select c.id as complex_id,c.display_name,a.access_scope,a.status
            from member_complex_access a join allowed_complexes ac on ac.complex_id=a.complex_id
            join apartment_complexes c on c.id=a.complex_id
            where a.organization_member_id=? order by c.id limit ? offset ?
            """,org,actor,membership,size+1,(long)page*size);
        // Only current active resident relationships; no roster contact/name, code, or token.
        var units=db.queryForList(SCOPE+"""
            select u.id,c.display_name,r.building_no,r.unit_no,u.status
            from resident_units u join allowed_complexes ac on ac.complex_id=u.complex_id
            join apartment_complexes c on c.id=u.complex_id
            join roster_entries r on r.id=u.roster_entry_id
            join resident_rosters rr on rr.id=r.roster_id and rr.organization_id=? and rr.complex_id=u.complex_id
            where u.organization_member_id=? and u.status='ACTIVE' and r.status='ACTIVE' and rr.status='ACTIVE'
            order by u.id limit ? offset ?
            """,org,actor,org,membership,size+1,(long)page*size);
        return Map.of("member",members.getFirst(),"complexes",page(scopes,size),"residentUnits",page(units,size));
    }
}
