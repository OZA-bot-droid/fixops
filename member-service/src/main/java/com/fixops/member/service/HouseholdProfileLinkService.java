package com.fixops.member.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.util.Map;

@Service
public class HouseholdProfileLinkService {
    private final JdbcTemplate db;
    private final HouseholdAccountService accounts;
    private final AssetUnitClient asset;
    private final HouseholdOccupancyProfileService profiles;
    public HouseholdProfileLinkService(JdbcTemplate db, HouseholdAccountService accounts,
                                       AssetUnitClient asset, HouseholdOccupancyProfileService profiles){
        this.db=db;this.accounts=accounts;this.asset=asset;this.profiles=profiles;
    }
    public record Request(String expectedOccupancyVersion,String expectedOccupancyStatus,
                          String expectedProfileSource,String rosterVersion,String rosterEntryId,
                          boolean confirmReplaceManual){}
    private static ResponseStatusException invalid(){return new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_INPUT");}
    private static ResponseStatusException conflict(){return new ResponseStatusException(HttpStatus.CONFLICT,"INVALID_STATE_TRANSITION");}
    private static ResponseStatusException denied(){return new ResponseStatusException(HttpStatus.FORBIDDEN,"ORG_ACCESS_DENIED");}
    static void validate(Request r){
        if(r==null||!("ACTIVE".equals(r.expectedOccupancyStatus())||"PENDING_ACTIVATION".equals(r.expectedOccupancyStatus()))
            ||!("NONE".equals(r.expectedProfileSource())||"MANUAL".equals(r.expectedProfileSource()))
            ||r.confirmReplaceManual()!= "MANUAL".equals(r.expectedProfileSource()))throw invalid();
        HouseholdOccupancyProfileService.decimal(r.expectedOccupancyVersion(),false);
        HouseholdOccupancyProfileService.decimal(r.rosterVersion(),true);
        HouseholdOccupancyProfileService.decimal(r.rosterEntryId(),false);
    }
    @Transactional
    public Map<String,Object> link(long actor,long org,long complex,long member,Request r){
        if(actor<=0||org<=0||complex<=0||member<=0)throw invalid();
        validate(r);
        accounts.scope(actor,org,complex,"ROSTER_READ","HOUSEHOLD_PROFILE_WRITE");
        if(db.queryForList("""
            select m.id from members m join household_accounts h on h.member_id=m.id
            where m.id=? and h.organization_id=? and h.complex_id=? and m.account_type='HOUSEHOLD'
            for update of m
            """,member,org,complex).size()!=1)throw denied();
        var rows=db.queryForList("""
            select h.location_id,h.building_no,h.unit_no,h.occupancy_status,h.occupancy_version
            from household_accounts h join organization_members om
              on om.member_id=h.member_id and om.organization_id=h.organization_id
            join members m on m.id=h.member_id
            where h.member_id=? and h.organization_id=? and h.complex_id=?
              and om.role='USER' and om.status='ACTIVE' and m.account_type='HOUSEHOLD' and not m.platform_admin
            for update of h
            """,member,org,complex);
        if(rows.size()!=1)throw denied();
        var home=rows.getFirst();
        long version=((Number)home.get("occupancy_version")).longValue();
        if(version!=HouseholdOccupancyProfileService.decimal(r.expectedOccupancyVersion(),false)
            ||!r.expectedOccupancyStatus().equals(home.get("occupancy_status")))throw conflict();
        if(db.queryForList("""
            select member_id from household_occupancies where member_id=? and occupancy_version=? and ended_at is null for update
            """,member,version).size()!=1)throw conflict();
        String source=db.queryForObject("select coalesce((select profile_source from household_occupancy_profiles where member_id=? and occupancy_version=?),'NONE')",String.class,member,version);
        if(!r.expectedProfileSource().equals(source))throw conflict();
        long location=((Number)home.get("location_id")).longValue();
        String building=(String)home.get("building_no"),unit=(String)home.get("unit_no");
        if(building==null||unit==null||building.isBlank()||unit.isBlank()||!asset.resolve(org,complex,building,unit).filter(id->id==location).isPresent())throw conflict();
        if("MANUAL".equals(source))profiles.replaceManualWithRoster(actor,org,complex,member,version,location,building,unit,r.rosterVersion(),r.rosterEntryId());
        else profiles.linkRoster(actor,org,complex,member,version,location,building,unit,r.rosterVersion(),r.rosterEntryId());
        return Map.of("memberId",Long.toString(member),"occupancyVersion",Long.toString(version),"profileSource","ROSTER");
    }
}
