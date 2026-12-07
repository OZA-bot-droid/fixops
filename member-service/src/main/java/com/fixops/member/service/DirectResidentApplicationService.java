package com.fixops.member.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;

@Service
public class DirectResidentApplicationService {
    private final JdbcTemplate db;
    private final AssetUnitClient asset;
    public DirectResidentApplicationService(JdbcTemplate db, AssetUnitClient asset) {
        this.db=db; this.asset=asset;
    }
    private static ResponseStatusException denied() { return new ResponseStatusException(HttpStatus.FORBIDDEN,"ORG_ACCESS_DENIED"); }
    private static ResponseStatusException missing() { return new ResponseStatusException(HttpStatus.NOT_FOUND,"RESOURCE_NOT_FOUND"); }
    private static ResponseStatusException conflict() { return new ResponseStatusException(HttpStatus.CONFLICT,"INVALID_STATE_TRANSITION"); }
    private boolean exists(String sql,Object... args) { return Boolean.TRUE.equals(db.queryForObject(sql,Boolean.class,args)); }
    private void verified(long actor) {
        if(!exists("select exists(select 1 from members where id=? and email_verified=true)",actor)) throw denied();
    }
    private static final String SCOPE = """
        select m.organization_id from complex_managements m
        join organizations o on o.id=m.organization_id
        join apartment_complexes c on c.id=m.complex_id
        where m.complex_id=? and m.status='ACTIVE' and o.status='ACTIVE'
          and o.kind='BUILDING' and c.verification_status='VERIFIED'
        """;
    private long scope(long complex) {
        var rows=db.queryForList(SCOPE,complex);
        if(rows.size()!=1) throw missing();
        return ((Number)rows.getFirst().get("organization_id")).longValue();
    }
    @Transactional(readOnly=true)
    public List<Map<String,Object>> complexes(long actor,String q,int page,int size) {
        verified(actor);
        return db.queryForList("""
            select c.id,c.display_name,c.road_address from apartment_complexes c
            where c.verification_status='VERIFIED' and exists (
                select 1 from complex_managements m join organizations o on o.id=m.organization_id
                where m.complex_id=c.id and m.status='ACTIVE' and o.status='ACTIVE' and o.kind='BUILDING')
              and (strpos(lower(c.display_name),lower(?))>0 or strpos(lower(c.road_address),lower(?))>0)
            order by c.display_name,c.id limit ? offset ?
            """,q,q,size,(long)page*size);
    }
    @Transactional(readOnly=true)
    public List<AssetUnitClient.DirectUnit> units(long actor,long complex) {
        verified(actor);
        long org=scope(complex);
        return asset.directUnits(org,complex);
    }
    @Transactional
    public Map<String,Object> apply(long actor,long complex,long location,String building,String unit) {
        // Same lock order as existing resident enrollment and roster management.
        long org=scope(complex);
        db.queryForList("select id from organizations where id=? for update",org);
        db.queryForList("select id from apartment_complexes where id=? for update",complex);
        if(scope(complex)!=org) throw conflict();
        db.queryForList("select id from members where id=? for update",actor);
        verified(actor);
        if(exists("select exists(select 1 from organization_members where organization_id=? and member_id=? and (role<>'USER' or status<>'ACTIVE'))",org,actor)) throw conflict();
        if(exists("""
            select exists(select 1 from member_complex_access a join organization_members m on m.id=a.organization_member_id
            where m.member_id=? and m.organization_id=? and a.complex_id=? and a.status='ACTIVE')
            """,actor,org,complex)) throw conflict();
        if(exists("select exists(select 1 from resident_enrollments e where e.member_id=? and e.complex_id=? and (e.status='PENDING_REVIEW' or (e.status='PENDING_VERIFICATION' and exists(select 1 from verification_challenges v where v.id=e.challenge_id and v.expires_at>now() and v.consumed_at is null and v.attempts<5))))",actor,complex)) throw conflict();
        if(exists("select exists(select 1 from direct_resident_applications where member_id=? and complex_id=? and status='PENDING_REVIEW')",actor,complex)) throw conflict();
        // Exact codes and stable ID must agree; never trust a browser-supplied location.
        if(asset.directUnits(org,complex).stream().noneMatch(u->u.locationId()==location&&u.buildingNo().equals(building)&&u.unitNo().equals(unit))) throw conflict();
        Long id=db.queryForObject("""
            insert into direct_resident_applications(member_id,organization_id,complex_id,location_id,building_no,unit_no)
            values (?,?,?,?,?,?) returning id
            """,Long.class,actor,org,complex,location,building,unit);
        db.update("""
            insert into audit_logs(actor_id,operation,target_type,target_id,organization_id,before_state,after_state)
            values (?,'DIRECT_RESIDENT_APPLY','direct_resident_application',?,?,null,'PENDING_REVIEW')
            """,actor,Long.toString(id),org);
        return Map.of("id",id,"status","PENDING_REVIEW");
    }
    @Transactional(readOnly=true)
    public List<Map<String,Object>> mine(long actor,int page,int size) {
        return db.queryForList("""
            select a.id,a.complex_id,c.display_name,a.building_no,a.unit_no,a.status,a.created_at,a.reviewed_at
            from direct_resident_applications a join apartment_complexes c on c.id=a.complex_id
            where a.member_id=? order by a.id desc limit ? offset ?
            """,actor,size,(long)page*size);
    }
}
