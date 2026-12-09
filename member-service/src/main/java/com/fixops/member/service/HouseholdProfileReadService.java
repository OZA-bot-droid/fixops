package com.fixops.member.service;

import com.fixops.member.security.RosterCrypto;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@Service
public class HouseholdProfileReadService {
    private final JdbcTemplate db;
    private final HouseholdAccountService accounts;
    private final RosterCrypto crypto;
    public HouseholdProfileReadService(JdbcTemplate db,HouseholdAccountService accounts,RosterCrypto crypto){
        this.db=db;this.accounts=accounts;this.crypto=crypto;
    }
    public record Result(String memberId,String occupancyVersion,String profileSource,String maskedName,String maskedContact) {}
    // Masked profile read requires its own effective permission.
    @Transactional
    public Result read(long actor,long org,long complex,long member,String expectedVersion){
        if(actor<=0||org<=0||complex<=0||member<=0)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_INPUT");
        long version=HouseholdOccupancyProfileService.decimal(expectedVersion,false);
        accounts.scope(actor,org,complex,"HOUSEHOLD_PROFILE_READ");
        var rows=db.queryForList("""
            select h.occupancy_version,coalesce(p.profile_source,'NONE') as profile_source,
                   p.name_ciphertext,p.contact_ciphertext
            from household_accounts h
            join members m on m.id=h.member_id and m.account_type='HOUSEHOLD' and not m.platform_admin
            join organization_members om on om.member_id=h.member_id and om.organization_id=h.organization_id
                and om.role='USER' and om.status='ACTIVE'
            join household_occupancies ho on ho.member_id=h.member_id and ho.occupancy_version=h.occupancy_version and ho.ended_at is null
            left join household_occupancy_profiles p on p.member_id=h.member_id and p.occupancy_version=h.occupancy_version
            where h.member_id=? and h.organization_id=? and h.complex_id=?
              and h.occupancy_status in ('ACTIVE','PENDING_ACTIVATION')
            for update of h,ho
            """,member,org,complex);
        if(rows.size()!=1)throw new ResponseStatusException(HttpStatus.FORBIDDEN,"ORG_ACCESS_DENIED");
        var row=rows.getFirst();
        if(((Number)row.get("occupancy_version")).longValue()!=version)
            throw new ResponseStatusException(HttpStatus.CONFLICT,"INVALID_STATE_TRANSITION");
        String source=(String)row.get("profile_source");
        String name=crypto.maskedProfile(member,version,"name",(String)row.get("name_ciphertext"));
        String contact=crypto.maskedProfile(member,version,"contact",(String)row.get("contact_ciphertext"));
        if(db.update("insert into audit_logs(actor_id,operation,target_type,target_id,organization_id) values (?,'HOUSEHOLD_PROFILE_READ','household',?,?)",actor,Long.toString(member),org)!=1)
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,"INTERNAL_ERROR");
        return new Result(Long.toString(member),Long.toString(version),source,name,contact);
    }
}
