package com.fixops.member.service;

import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@Service
public class HouseholdAuthorizationService {
    private final JdbcTemplate db;
    public HouseholdAuthorizationService(JdbcTemplate db){this.db=db;}
    public record Scope(long memberId,long membershipId,long organizationId,long complexId,long locationId,long occupancyVersion) {}
    private static ResponseStatusException denied(){return new ResponseStatusException(HttpStatus.FORBIDDEN,"ORG_ACCESS_DENIED");}

    // Current authoritative scope, not a frontend-supplied location or JWT membership.
    public Scope current(long memberId){
        var rows=db.queryForList("""
            select h.member_id,om.id as membership_id,h.organization_id,h.complex_id,h.location_id,h.occupancy_version
            from household_accounts h
            join members m on m.id=h.member_id
            join organization_members om on om.member_id=h.member_id and om.organization_id=h.organization_id
            join organizations o on o.id=h.organization_id
            join complex_managements cm on cm.organization_id=h.organization_id and cm.complex_id=h.complex_id
            join apartment_complexes c on c.id=h.complex_id
            join household_occupancies ho on ho.member_id=h.member_id and ho.occupancy_version=h.occupancy_version
            where h.member_id=? and m.account_type='HOUSEHOLD' and not m.platform_admin
              and not m.must_change_password and h.occupancy_status='ACTIVE' and h.occupancy_version>0
              and ho.ended_at is null and om.role='USER' and om.status='ACTIVE'
              and o.status='ACTIVE' and o.kind='BUILDING' and cm.status='ACTIVE'
              and c.verification_status='VERIFIED'
            """,memberId);
        if(rows.size()!=1)throw denied();
        var r=rows.getFirst();
        return new Scope(memberId,n(r,"membership_id"),n(r,"organization_id"),n(r,"complex_id"),n(r,"location_id"),n(r,"occupancy_version"));
    }
    // Display metadata only; never participates in scope equality or JWT authorization.
    public java.util.Optional<String> displayName(Scope scope){
        return db.queryForList("""
            select c.display_name from apartment_complexes c
            join complex_managements cm on cm.complex_id=c.id
            where c.id=? and cm.organization_id=? and cm.status='ACTIVE'
              and c.verification_status='VERIFIED'
            """, String.class, scope.complexId(), scope.organizationId()).stream()
            .filter(name -> name != null && !name.isBlank()).map(String::strip).findFirst();
    }
    public Scope requireSession(long memberId,UUID sid,long version){
        var scope=current(memberId);
        if(version<=0||scope.occupancyVersion()!=version)throw denied();
        if(!Boolean.TRUE.equals(db.queryForObject("""
            select exists(select 1 from auth_sessions
            where id=? and member_id=? and occupancy_version=? and revoked=false and expires_at>now())
            """,Boolean.class,sid,memberId,version)))throw denied();
        return scope;
    }
    public Scope requireResource(long memberId,UUID sid,long version,long organizationId,Long complexId,Long locationId){
        var scope=requireSession(memberId,sid,version);
        // Do not allow broader or common-area scopes until their policy is implemented.
        if(scope.organizationId()!=organizationId||complexId==null||scope.complexId()!=complexId
                ||locationId==null||scope.locationId()!=locationId)throw denied();
        return scope;
    }
    // Only WorkOrder may ask for a report target outside the household's own UNIT.
    public Scope requireReportTarget(long memberId,UUID sid,long version,long organizationId,Long complexId,Long locationId,AssetUnitClient asset){
        var scope=requireSession(memberId,sid,version);
        if(scope.organizationId()!=organizationId||complexId==null||scope.complexId()!=complexId||locationId==null||locationId<=0)
            throw denied();
        var own=asset.reportTarget(organizationId,complexId,scope.locationId());
        if(!"UNIT".equals(own.locationType()))throw denied();
        var target=scope.locationId()==locationId?own:asset.reportTarget(organizationId,complexId,locationId);
        if(!allowsReportTarget(scope.locationId(),locationId,target.locationType()))throw denied();
        var latest=requireSession(memberId,sid,version);
        if(!scope.equals(latest))throw denied();
        return scope;
    }
    public Scope requireAiChat(long memberId,UUID sid,long version,long organizationId,Long complexId,AssetUnitClient asset){
        var scope=requireSession(memberId,sid,version);
        if(scope.organizationId()!=organizationId||complexId==null||scope.complexId()!=complexId)throw denied();
        if(!"UNIT".equals(asset.reportTarget(organizationId,complexId,scope.locationId()).locationType()))throw denied();
        if(!scope.equals(requireSession(memberId,sid,version)))throw denied();
        return scope;
    }
    static boolean allowsReportTarget(long ownLocation,long targetLocation,String targetType){
        return "UNIT".equals(targetType) && ownLocation == targetLocation
                || ownLocation != targetLocation && ("COMMON_AREA".equals(targetType)
                    || "BUILDING".equals(targetType) || "COMPLEX".equals(targetType));
    }
    static long n(Map<String,Object> row,String key){return ((Number)row.get(key)).longValue();}
}
