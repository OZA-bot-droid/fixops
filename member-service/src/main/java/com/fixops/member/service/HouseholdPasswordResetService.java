package com.fixops.member.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** Credential-only recovery. Never closes occupancy, revokes membership, or changes profiles. */
@Service
public class HouseholdPasswordResetService {
    private final JdbcTemplate db;
    private final HouseholdAccountService accounts;
    private final AuthService auth;
    private final PasswordEncoder encoder;
    private final SecureRandom random=new SecureRandom();
    public HouseholdPasswordResetService(JdbcTemplate db,HouseholdAccountService accounts,AuthService auth,PasswordEncoder encoder){
        this.db=db;this.accounts=accounts;this.auth=auth;this.encoder=encoder;
    }
    private static ResponseStatusException invalid(){return new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_INPUT");}
    private static ResponseStatusException conflict(){return new ResponseStatusException(HttpStatus.CONFLICT,"INVALID_STATE_TRANSITION");}
    private static String digest(String code){return HouseholdAccountService.digest("household-password-reset:"+code);}
    private String secret(){byte[] bytes=new byte[32];random.nextBytes(bytes);return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);}
    static String normalizeLoginId(String raw){
        if(raw==null)throw invalid();
        String id=raw.strip().toLowerCase(Locale.ROOT);
        if(!id.matches("hh-[a-z0-9][a-z0-9-]{2,95}"))throw invalid();
        return id;
    }
    private static long n(Map<String,Object> row,String key){return ((Number)row.get(key)).longValue();}
    private static final String ACTIVE="""
        select h.occupancy_version,m.login_id,m.must_change_password
        from household_accounts h join members m on m.id=h.member_id
        join organization_members om on om.member_id=h.member_id and om.organization_id=h.organization_id
        join organizations o on o.id=h.organization_id
        join complex_managements cm on cm.organization_id=h.organization_id and cm.complex_id=h.complex_id
        join apartment_complexes c on c.id=h.complex_id
        join household_occupancies ho on ho.member_id=h.member_id and ho.occupancy_version=h.occupancy_version
        where h.member_id=? and h.organization_id=? and h.complex_id=?
          and h.occupancy_status='ACTIVE' and h.occupancy_version>0 and ho.ended_at is null
          and m.account_type='HOUSEHOLD' and not m.platform_admin
          and om.role='USER' and om.status='ACTIVE' and o.kind='BUILDING' and o.status='ACTIVE'
          and cm.status='ACTIVE' and c.verification_status='VERIFIED'
        for update of h
        """;
    private void lockMember(long member){db.queryForList("select id from members where id=? for update",member);}
    private void lockScope(long org,long complex){
        db.queryForList("select id from organizations where id=? for update",org);
        db.queryForList("select id from apartment_complexes where id=? for update",complex);
    }
    @Transactional
    public Map<String,Object> issue(long actor,long org,long complex,long member,String expectedVersion,String rawReason){
        if(actor<=0||org<=0||complex<=0||member<=0||rawReason==null)throw invalid();
        String reason=rawReason.strip();
        if(reason.isEmpty()||reason.length()>200||reason.codePoints().anyMatch(Character::isISOControl))throw invalid();
        long expected=HouseholdOccupancyProfileService.decimal(expectedVersion,false);
        accounts.scope(actor,org,complex,"HOUSEHOLD_READ","HOUSEHOLD_PASSWORD_RESET");
        // accounts.scope locks organization -> complex and checks current grants.
        // Scope predicate before member lock avoids locking an unrelated member.
        if(!Boolean.TRUE.equals(db.queryForObject("select exists(select 1 from household_accounts where member_id=? and organization_id=? and complex_id=?)",Boolean.class,member,org,complex)))throw conflict();
        lockMember(member);
        var rows=db.queryForList(ACTIVE,member,org,complex);
        if(rows.size()!=1||n(rows.getFirst(),"occupancy_version")!=expected)throw conflict();
        String code=secret();
        auth.revokeMemberSessions(member);
        db.update("delete from household_activation_codes where member_id=?",member);
        db.update("delete from password_reset_tokens where member_id=?",member);
        db.update("update verification_challenges set consumed_at=now() where member_id=? and consumed_at is null",member);
        if(db.update("update members set password_hash=?,must_change_password=true where id=? and account_type='HOUSEHOLD'",encoder.encode(secret()),member)!=1)throw conflict();
        db.update("""
            insert into household_password_reset_codes(member_id,occupancy_version,code_hash,issued_by,expires_at,reason)
            values (?,?,?,?,now()+interval '30 minutes',?)
            on conflict(member_id) do update set occupancy_version=excluded.occupancy_version,
              code_hash=excluded.code_hash,issued_by=excluded.issued_by,issued_at=now(),expires_at=excluded.expires_at,
              consumed_at=null,attempts=0,reason=excluded.reason
            """,member,expected,digest(code),actor,reason);
        audit(actor,org,member,"HOUSEHOLD_PASSWORD_RESET_ISSUE");
        return Map.of("memberId",Long.toString(member),"loginId",rows.getFirst().get("login_id"),"occupancyVersion",Long.toString(expected),"resetCode",code,"expiresInSeconds",1800);
    }
    /** Return false on a wrong code, so the attempt counter commits before the controller rejects it. */
    @Transactional
    public boolean confirm(String rawId,String code,String password){
        String loginId=normalizeLoginId(rawId);
        if(!HouseholdLifecycleService.validPassword(password)||password.isBlank()||code==null||!code.matches("[A-Za-z0-9_-]{43}"))throw invalid();
        var identity=db.queryForList("""
            select h.member_id,h.organization_id,h.complex_id from household_accounts h
            join members m on m.id=h.member_id where m.login_id=? and m.account_type='HOUSEHOLD'
            """,loginId);
        if(identity.size()!=1)return false;
        long member=n(identity.getFirst(),"member_id"),org=n(identity.getFirst(),"organization_id"),complex=n(identity.getFirst(),"complex_id");
        lockScope(org,complex);lockMember(member);
        var rows=db.queryForList(ACTIVE,member,org,complex);
        if(rows.size()!=1||!loginId.equals(rows.getFirst().get("login_id"))||!Boolean.TRUE.equals(rows.getFirst().get("must_change_password")))return false;
        long version=n(rows.getFirst(),"occupancy_version");
        var codes=db.queryForList("""
            select code_hash,attempts from household_password_reset_codes
            where member_id=? and occupancy_version=? and consumed_at is null and expires_at>now()
            for update
            """,member,version);
        if(codes.size()!=1||n(codes.getFirst(),"attempts")>=5)return false;
        String stored=(String)codes.getFirst().get("code_hash");
        if(!MessageDigest.isEqual(stored.getBytes(StandardCharsets.US_ASCII),digest(code).getBytes(StandardCharsets.US_ASCII))){
            db.update("update household_password_reset_codes set attempts=attempts+1 where member_id=? and occupancy_version=?",member,version);
            return false;
        }
        if(db.update("update household_password_reset_codes set consumed_at=now() where member_id=? and occupancy_version=? and consumed_at is null and expires_at>now() and attempts<5",member,version)!=1)return false;
        auth.revokeMemberSessions(member);
        if(db.update("update members set password_hash=?,must_change_password=false where id=? and account_type='HOUSEHOLD' and must_change_password",encoder.encode(password),member)!=1)throw conflict();
        audit(member,org,member,"HOUSEHOLD_PASSWORD_RESET_COMPLETE");
        return true;
    }
    private void audit(long actor,long org,long target,String operation){
        db.update("insert into audit_logs(actor_id,operation,target_type,target_id,organization_id) values (?,?,'household',?,?)",actor,operation,Long.toString(target),org);
    }
}
