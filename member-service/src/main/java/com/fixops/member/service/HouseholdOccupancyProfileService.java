package com.fixops.member.service;

import com.fixops.member.security.RosterCrypto;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@Service
public class HouseholdOccupancyProfileService {
    private final JdbcTemplate db;
    private final RosterCrypto crypto;
    public HouseholdOccupancyProfileService(JdbcTemplate db,RosterCrypto crypto){this.db=db;this.crypto=crypto;}
    static long decimal(String value,boolean zeroAllowed){
        if(value==null||!value.matches(zeroAllowed?"0|[1-9][0-9]{0,18}":"[1-9][0-9]{0,18}"))throw invalid();
        try{return Long.parseLong(value);}catch(NumberFormatException ex){throw invalid();}
    }
    private static ResponseStatusException invalid(){return new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_INPUT");}
    private static ResponseStatusException conflict(){return new ResponseStatusException(HttpStatus.CONFLICT,"INVALID_STATE_TRANSITION");}

    // Only called by the authorized issuance transaction after org/complex/member/household locks.
    // No public endpoint; never expose decrypted values or overwrite an existing snapshot.
    @Transactional(propagation=Propagation.MANDATORY)
    public void linkRoster(long actor,long org,long complex,long member,long version,long location,
                           String building,String unit,String expectedRosterVersion,String rosterEntryId){
        storeRoster(actor,org,complex,member,version,location,building,unit,expectedRosterVersion,rosterEntryId,false);
    }

    @Transactional(propagation=Propagation.MANDATORY)
    public void replaceManualWithRoster(long actor,long org,long complex,long member,long version,long location,
                           String building,String unit,String expectedRosterVersion,String rosterEntryId){
        storeRoster(actor,org,complex,member,version,location,building,unit,expectedRosterVersion,rosterEntryId,true);
    }

    private void storeRoster(long actor,long org,long complex,long member,long version,long location,
                             String building,String unit,String expectedRosterVersion,String rosterEntryId,boolean replaceManual){
        long expected=decimal(expectedRosterVersion,true),entry=decimal(rosterEntryId,false);
        var rows=db.queryForList("""
            select e.id,e.name,e.contact_ciphertext,e.contact_lookup_hmac,r.id as roster_id
            from roster_entries e join resident_rosters r on r.id=e.roster_id
            where e.id=? and r.organization_id=? and r.complex_id=? and r.version=? and r.status='ACTIVE'
                and e.status='ACTIVE' and e.building_no=? and e.unit_no=?
                and (e.location_id is null or e.location_id=?)
                and (e.move_in is null or e.move_in<=current_date) and e.move_out is null
            for update of r,e
            """,entry,org,complex,expected,building,unit,location);
        if(rows.size()!=1)throw conflict();
        var row=rows.getFirst();
        long roster=((Number)row.get("roster_id")).longValue();
        String name=(String)row.get("name");
        String contact=crypto.verifiedContact(roster,(String)row.get("contact_ciphertext"),(String)row.get("contact_lookup_hmac"));
        String nameCipher=crypto.encryptProfile(member,version,"name",name);
        String contactCipher=crypto.encryptProfile(member,version,"contact",contact);
        if(replaceManual){
            if(db.update("""
                update household_occupancy_profiles set profile_source='ROSTER',roster_entry_id=?,
                    name_ciphertext=?,contact_ciphertext=?,updated_by=?,updated_at=now()
                where member_id=? and occupancy_version=? and profile_source='MANUAL'
                """,entry,nameCipher,contactCipher,actor,member,version)!=1)throw conflict();
            db.update("""
                insert into audit_logs(actor_id,operation,target_type,target_id,organization_id,before_state,after_state)
                values (?,'HOUSEHOLD_PROFILE_ROSTER_REPLACE','household',?,?,'MANUAL','ROSTER')
                """,actor,Long.toString(member),org);
            return;
        }
        if(db.update("""
            insert into household_occupancy_profiles(member_id,occupancy_version,profile_source,roster_entry_id,
                name_ciphertext,contact_ciphertext,created_by,updated_by)
            values (?,?,'ROSTER',?,?,?,?,?)
            """,member,version,entry,nameCipher,contactCipher,actor,actor)!=1)throw conflict();
        db.update("insert into audit_logs(actor_id,operation,target_type,target_id,organization_id) values (?,'HOUSEHOLD_PROFILE_ROSTER_LINK','household',?,?)",actor,Long.toString(member),org);
    }

    // Caller holds the same scope locks used by roster imports and manual roster edits.
    @Transactional(propagation=Propagation.MANDATORY)
    public void linkManual(long actor,long org,long complex,long member,long version,long location,
                           String building,String unit,String rawName,String rawContact){
        String name=rawName==null?null:rawName.strip();
        String contact=rawContact==null?null:rawContact.strip();
        if(name!=null&&name.isEmpty())name=null;
        if(contact!=null&&contact.isEmpty())contact=null;
        if((name==null&&contact==null)||(name!=null&&(name.length()>100||name.codePoints().anyMatch(Character::isISOControl)))
            ||(contact!=null&&contact.length()>30))throw invalid();
        if(contact!=null){try{contact=crypto.normalize(contact);}catch(IllegalArgumentException ex){throw invalid();}}
        // Same candidate eligibility as Phase 6.7b. An unavailable dependency is not an empty roster.
        if(Boolean.TRUE.equals(db.queryForObject("""
            select exists(select 1 from roster_entries e join resident_rosters r on r.id=e.roster_id
            where r.organization_id=? and r.complex_id=? and r.status='ACTIVE'
              and e.status='ACTIVE' and e.building_no=? and e.unit_no=?
              and (e.location_id is null or e.location_id=?)
              and (e.move_in is null or e.move_in<=current_date) and e.move_out is null)
            """,Boolean.class,org,complex,building,unit,location)))throw conflict();
        String nameCipher=name==null?null:crypto.encryptProfile(member,version,"name",name);
        String contactCipher=contact==null?null:crypto.encryptProfile(member,version,"contact",contact);
        if(db.update("""
            insert into household_occupancy_profiles(member_id,occupancy_version,profile_source,
                name_ciphertext,contact_ciphertext,created_by,updated_by)
            values (?,?,'MANUAL',?,?,?,?)
            """,member,version,nameCipher,contactCipher,actor,actor)!=1)throw conflict();
        db.update("insert into audit_logs(actor_id,operation,target_type,target_id,organization_id) values (?,'HOUSEHOLD_PROFILE_MANUAL_LINK','household',?,?)",actor,Long.toString(member),org);
    }
}
