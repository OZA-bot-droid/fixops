package com.fixops.member.service;

import com.fixops.member.security.RosterCrypto;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;

@Service
public class HouseholdRosterCandidateService {
    private static final int MAX_CANDIDATES=100;
    private final JdbcTemplate db;
    private final HouseholdAccountService accounts;
    private final AssetUnitClient asset;
    private final RosterCrypto crypto;

    public HouseholdRosterCandidateService(JdbcTemplate db,HouseholdAccountService accounts,
                                           AssetUnitClient asset,RosterCrypto crypto){
        this.db=db;this.accounts=accounts;this.asset=asset;this.crypto=crypto;
    }
    public record Candidate(String rosterEntryId,String name,String maskedContact){}
    public record Result(String memberId,String occupancyStatus,String occupancyVersion,
                         String rosterVersion,String matchType,int candidateCount,List<Candidate> candidates){}
    private static ResponseStatusException denied(){return new ResponseStatusException(HttpStatus.FORBIDDEN,"ORG_ACCESS_DENIED");}
    private static ResponseStatusException conflict(){return new ResponseStatusException(HttpStatus.CONFLICT,"INVALID_STATE_TRANSITION");}
    private static long number(Map<String,Object> row,String key){return ((Number)row.get(key)).longValue();}

    // The existing scope method locks organization -> complex, shared by roster writes/reset.
    // Do not use readOnly=true because scope acquires row locks and the access is audited.
    @Transactional
    public Result find(long actor,long org,long complex,long member){
        if(actor<=0||org<=0||complex<=0||member<=0)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_INPUT");
        accounts.scope(actor,org,complex,"ROSTER_READ");
        var households=db.queryForList("""
            select h.location_id,h.building_no,h.unit_no,h.occupancy_status,h.occupancy_version
            from household_accounts h
            join members m on m.id=h.member_id and m.account_type='HOUSEHOLD' and not m.platform_admin
            join organization_members om on om.member_id=h.member_id and om.organization_id=h.organization_id
                and om.status='ACTIVE' and om.role='USER'
            where h.member_id=? and h.organization_id=? and h.complex_id=?
            """,member,org,complex);
        if(households.size()!=1)throw denied();
        var h=households.getFirst();
        long location=number(h,"location_id");
        String building=(String)h.get("building_no"),unit=(String)h.get("unit_no");
        if(building==null||unit==null||building.isBlank()||unit.isBlank())throw conflict();
        // Validate the authoritative current UNIT and its codes, not merely the stored ID.
        if(!asset.resolve(org,complex,building,unit).filter(id->id==location).isPresent())throw conflict();
        var rosters=db.queryForList("""
            select id,version from resident_rosters
            where organization_id=? and complex_id=? and status='ACTIVE'
            """,org,complex);
        if(rosters.size()>1)throw conflict();
        String rosterVersion=null;
        var candidates=new ArrayList<Candidate>();
        if(!rosters.isEmpty()){
            long roster=number(rosters.getFirst(),"id");
            rosterVersion=Long.toString(number(rosters.getFirst(),"version"));
            var rows=db.queryForList("""
                select e.id,e.name,e.contact_ciphertext,e.contact_lookup_hmac
                from roster_entries e
                join resident_rosters r on r.id=e.roster_id
                where r.id=? and r.organization_id=? and r.complex_id=? and r.status='ACTIVE'
                    and e.status='ACTIVE' and e.building_no=? and e.unit_no=?
                    and (e.location_id is null or e.location_id=?)
                    and (e.move_in is null or e.move_in<=current_date)
                    and e.move_out is null
                order by e.id limit ?
                """,roster,org,complex,building,unit,location,MAX_CANDIDATES+1);
            // Do not silently classify a truncated list as a unique match.
            if(rows.size()>MAX_CANDIDATES)throw conflict();
            for(var row:rows){
                candidates.add(new Candidate(Long.toString(number(row,"id")),(String)row.get("name"),
                    crypto.maskedContact(roster,(String)row.get("contact_ciphertext"),(String)row.get("contact_lookup_hmac"))));
            }
        }
        db.update("insert into audit_logs(actor_id,operation,target_type,target_id,organization_id) values (?,'HOUSEHOLD_ROSTER_CANDIDATES_READ','household',?,?)",
                  actor,Long.toString(member),org);
        String type=candidates.isEmpty()?"NONE":candidates.size()==1?"SINGLE":"MULTIPLE";
        return new Result(Long.toString(member),(String)h.get("occupancy_status"),Long.toString(number(h,"occupancy_version")),
                          rosterVersion,type,candidates.size(),List.copyOf(candidates));
    }
}
