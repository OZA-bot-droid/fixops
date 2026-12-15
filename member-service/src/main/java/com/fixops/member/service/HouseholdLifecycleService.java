package com.fixops.member.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.security.SecureRandom;
import java.nio.charset.StandardCharsets;
import java.util.*;

@Service
public class HouseholdLifecycleService {
    private final JdbcTemplate db;
    private final HouseholdAccountService accounts;
    private final AssetUnitClient asset;
    private final PasswordEncoder encoder;
    private final AuthService auth;
    private final SecureRandom random=new SecureRandom();
    public HouseholdLifecycleService(JdbcTemplate db,HouseholdAccountService accounts,AssetUnitClient asset,PasswordEncoder encoder,AuthService auth){
        this.db=db;this.accounts=accounts;this.asset=asset;this.encoder=encoder;this.auth=auth;
    }
    private static ResponseStatusException invalid(){return new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_INPUT");}
    private static ResponseStatusException conflict(){return new ResponseStatusException(HttpStatus.CONFLICT,"INVALID_STATE_TRANSITION");}
    private static ResponseStatusException denied(){return new ResponseStatusException(HttpStatus.FORBIDDEN,"ORG_ACCESS_DENIED");}
    private static long number(Map<String,Object> row,String key){return ((Number)row.get(key)).longValue();}
    private boolean exists(String sql,Object... args){return Boolean.TRUE.equals(db.queryForObject(sql,Boolean.class,args));}
    private String randomPassword(){byte[] b=new byte[32];random.nextBytes(b);return Base64.getUrlEncoder().withoutPadding().encodeToString(b);}
    static boolean validPassword(String password){return password!=null && password.length()>=12 && password.getBytes(StandardCharsets.UTF_8).length<=72;}
    @Transactional
    public Map<String,Object> activate(String loginId,String code,String password){
        if(!validPassword(password)||loginId==null||!loginId.matches("hh-[a-z0-9][a-z0-9-]{2,95}")||code==null||!code.matches("[A-Za-z0-9_-]{43}"))throw invalid();
        var identities=db.queryForList("""
            select h.member_id,h.organization_id,h.complex_id
            from household_accounts h join members m on m.id=h.member_id
            where m.login_id=? and m.account_type='HOUSEHOLD'
            """,loginId);
        if(identities.size()!=1)throw invalid();
        var identity=identities.getFirst();
        long member=number(identity,"member_id"),org=number(identity,"organization_id"),complex=number(identity,"complex_id");
        // Same organization -> complex -> member -> household lock order as reset.
        db.queryForList("select id from organizations where id=? for update",org);
        db.queryForList("select id from apartment_complexes where id=? for update",complex);
        db.queryForList("select id from members where id=? for update",member);
        var rows=db.queryForList("""
            select h.location_id,h.occupancy_version
            from household_accounts h join members m on m.id=h.member_id
            join organization_members om on om.organization_id=h.organization_id and om.member_id=h.member_id
            join organizations o on o.id=h.organization_id
            join complex_managements cm on cm.organization_id=h.organization_id and cm.complex_id=h.complex_id
            join apartment_complexes c on c.id=h.complex_id
            join household_occupancies ho on ho.member_id=h.member_id and ho.occupancy_version=h.occupancy_version
            join household_activation_codes ac on ac.member_id=h.member_id and ac.occupancy_version=h.occupancy_version
            where h.member_id=? and h.organization_id=? and h.complex_id=? and m.login_id=?
              and m.account_type='HOUSEHOLD' and h.occupancy_status='PENDING_ACTIVATION'
              and om.role='USER' and om.status='ACTIVE' and o.kind='BUILDING' and o.status='ACTIVE'
              and cm.status='ACTIVE' and c.verification_status='VERIFIED' and ho.ended_at is null
              and ac.code_hash=? and ac.consumed_at is null and ac.expires_at>now()
            for update of h,ac
            """,member,org,complex,loginId,HouseholdAccountService.digest(code));
        if(rows.size()!=1)throw invalid();
        long version=number(rows.getFirst(),"occupancy_version"),location=number(rows.getFirst(),"location_id");
        if(asset.directUnits(org,complex).stream().noneMatch(u->u.locationId()==location))throw invalid();
        if(db.update("""
            update household_activation_codes set consumed_at=now()
            where member_id=? and occupancy_version=? and consumed_at is null and expires_at>now()
            """,member,version)!=1)throw invalid();
        db.update("update members set password_hash=?,must_change_password=false where id=? and account_type='HOUSEHOLD'",encoder.encode(password),member);
        db.update("update household_accounts set occupancy_status='ACTIVE' where member_id=?",member);
        // Activation creates no JWT, refresh cookie or resident access yet.
        audit(member,org,member,"HOUSEHOLD_ACTIVATE");
        return Map.of("activated",true,"loginEnabled",false);
    }
    @Transactional
    public Map<String,Object> reset(long actor,long org,long complex,long member){
        accounts.scope(actor,org,complex,"HOUSEHOLD_RESET");
        var rows=db.queryForList("""
            select h.occupancy_status,h.occupancy_version,h.building_no,h.unit_no
            from household_accounts h join members m on m.id=h.member_id
            where h.member_id=? and h.organization_id=? and h.complex_id=? and m.account_type='HOUSEHOLD'
            """,member,org,complex);
        if(rows.size()!=1)throw denied();
        db.queryForList("select id from members where id=? for update",member);
        var locked=db.queryForList("select occupancy_status,occupancy_version from household_accounts where member_id=? for update",member);
        if(locked.size()!=1)throw denied();
        var row=locked.getFirst();
        long version=number(row,"occupancy_version");
        // Revoke all authentication sessions even if already vacant; retries are safe.
        auth.revokeMemberSessions(member);
        db.update("delete from household_password_reset_codes where member_id=?",member);
        db.update("delete from household_activation_codes where member_id=?",member);
        db.update("delete from password_reset_tokens where member_id=?",member);
        db.update("delete from member_phone_contacts where member_id=?",member);
        db.update("update verification_challenges set consumed_at=now() where member_id=? and consumed_at is null",member);
        db.update("update member_complex_access a set status='REVOKED' from organization_members om where a.organization_member_id=om.id and om.member_id=? and om.organization_id=? and a.status='ACTIVE'",member,org);
        db.update("update household_occupancies set ended_at=now() where member_id=? and occupancy_version=? and ended_at is null",member,version);
        String label=Objects.toString(rows.getFirst().get("building_no"),"")+" / "+Objects.toString(rows.getFirst().get("unit_no"),"");
        db.update("update members set password_hash=?,display_name=?,must_change_password=true where id=? and account_type='HOUSEHOLD'",encoder.encode(randomPassword()),label,member);
        db.update("update household_accounts set occupancy_status='VACANT',last_reset_at=now() where member_id=?",member);
        audit(actor,org,member,"HOUSEHOLD_RESET");
        return Map.of("memberId",member,"occupancyStatus","VACANT","occupancyVersion",version);
    }
    private void audit(long actor,long org,long target,String operation){
        db.update("insert into audit_logs(actor_id,operation,target_type,target_id,organization_id) values (?,?,'household',?,?)",actor,operation,Long.toString(target),org);
    }
}
