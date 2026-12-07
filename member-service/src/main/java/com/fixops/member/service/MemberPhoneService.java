package com.fixops.member.service;

import com.fixops.member.security.RosterCrypto;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.*;

@Service
public class MemberPhoneService {
    private final JdbcTemplate db;
    private final VerificationService verification;
    private final VerificationDelivery delivery;
    private final RosterCrypto crypto;
    private final PasswordEncoder passwords;
    private final AuthSessionCache sessions;
    private final RequestRateLimiter limiter;
    private final String key;
    public MemberPhoneService(JdbcTemplate db, VerificationService verification,
        VerificationDelivery delivery, RosterCrypto crypto, PasswordEncoder passwords,
        AuthSessionCache sessions, RequestRateLimiter limiter,
        @Value("${fixops.verification.hash-key:}") String key) {
        this.db=db; this.verification=verification; this.delivery=delivery;
        this.crypto=crypto; this.passwords=passwords; this.sessions=sessions;
        this.limiter=limiter; this.key=key;
    }
    private ResponseStatusException error(HttpStatus status,String code) {
        return new ResponseStatusException(status,code);
    }
    private String normalize(String phone) {
        try { return crypto.normalize(phone); }
        catch(IllegalArgumentException e) { throw error(HttpStatus.BAD_REQUEST,"INVALID_INPUT"); }
    }
    // Shared with the future email recovery service. Domain separation from roster/OTP lookup.
    public String lookup(String normalized) {
        try {
            byte[] bytes=Base64.getDecoder().decode(key);
            if(bytes.length!=32) throw new IllegalArgumentException();
            Mac mac=Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(bytes,"HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(("member-phone:"+normalized).getBytes(StandardCharsets.UTF_8)));
        } catch(GeneralSecurityException|IllegalArgumentException e) {
            throw error(HttpStatus.SERVICE_UNAVAILABLE,"DEPENDENCY_UNAVAILABLE");
        }
    }
    private String purpose() {
        if(!delivery.residentSmsEnabled()) throw error(HttpStatus.SERVICE_UNAVAILABLE,"DEPENDENCY_UNAVAILABLE");
        return delivery.mock("MEMBER_PHONE")?"MEMBER_PHONE_DEMO":"MEMBER_PHONE";
    }
    private void authorize(long member,UUID sid,String password) {
        var rows=db.queryForList("select password_hash,email_verified from members where id=? for update",member);
        if(rows.isEmpty()||!Boolean.TRUE.equals(rows.getFirst().get("email_verified")))
            throw error(HttpStatus.FORBIDDEN,"ORG_ACCESS_DENIED");
        var active=db.queryForList("select id from auth_sessions where id=? and member_id=? and revoked=false and expires_at>now() for update",sid,member);
        if(active.isEmpty()) throw error(HttpStatus.UNAUTHORIZED,"INVALID_SESSION");
        try {
            if(!sessions.isActive(sid,member)) throw error(HttpStatus.UNAUTHORIZED,"INVALID_SESSION");
        } catch(org.springframework.dao.DataAccessException e) {
            throw error(HttpStatus.SERVICE_UNAVAILABLE,"SESSION_STORE_UNAVAILABLE");
        }
        if(!passwords.matches(password,(String)rows.getFirst().get("password_hash")))
            throw error(HttpStatus.BAD_REQUEST,"INVALID_INPUT");
    }
    @Transactional(readOnly=true)
    public Map<String,Object> status(long member) {
        var rows=db.queryForList("select phone_last4,verification_mode,verified_at from member_phone_contacts where member_id=?",member);
        if(rows.isEmpty()) return Map.of("registered",false);
        var r=rows.getFirst();
        return Map.of("registered",true,"maskedPhone","***-****-"+r.get("phone_last4"),"verificationMode",r.get("verification_mode"));
    }
    private void limits(String operation,long member,String lookup) {
        limiter.check(operation+"-global","all",120,60);
        limiter.check(operation+"-member",Long.toString(member),5,300);
        limiter.check(operation+"-phone",lookup,10,3600);
    }
    @Transactional
    public Map<String,Object> request(long member,UUID sid,String phone,String password) {
        String normalized=normalize(phone), hash=lookup(normalized);
        limits("member-phone-request",member,hash);
        authorize(member,sid,password);
        String purpose=purpose();
        var issued=verification.issue(member,purpose,normalized);
        var result=new LinkedHashMap<String,Object>();
        result.put("challengeId",issued.challengeId());
        if("MEMBER_PHONE_DEMO".equals(purpose)&&issued.demoCode()!=null) result.put("demoCode",issued.demoCode());
        return result;
    }
    @Transactional
    public Map<String,Object> verify(long member,UUID sid,String phone,String password,UUID challenge,String code) {
        String normalized=normalize(phone), hash=lookup(normalized);
        limits("member-phone-verify",member,hash);
        authorize(member,sid,password);
        String purpose=purpose(), mode="MEMBER_PHONE_DEMO".equals(purpose)?"DEMO":"SMS";
        // Return normally on invalid OTP so VerificationService's attempt increment commits.
        if(!verification.consume(member,purpose,challenge,code,normalized)) return Map.of("verified",false);
        // Serialize competing claims on one phone. Do not overwrite a real recovery contact in demo mode.
        db.queryForList("select pg_advisory_xact_lock(hashtextextended(?,0))","member-phone:"+mode+":"+hash);
        if(Boolean.TRUE.equals(db.queryForObject("select exists(select 1 from member_phone_contacts where phone_lookup_hmac=? and verification_mode=? and member_id<>?)",Boolean.class,hash,mode,member)))
            return Map.of("verified",false);
        int changed=db.update("""
            insert into member_phone_contacts(member_id,phone_lookup_hmac,phone_last4,verification_mode)
            values (?,?,?,?) on conflict(member_id) do update set phone_lookup_hmac=excluded.phone_lookup_hmac,
                phone_last4=excluded.phone_last4,verification_mode=excluded.verification_mode,verified_at=now()
            where member_phone_contacts.verification_mode<>'SMS' or excluded.verification_mode='SMS'
            """,member,hash,normalized.substring(normalized.length()-4),mode);
        if(changed!=1) return Map.of("verified",false);
        db.update("insert into audit_logs(actor_id,operation,target_type,target_id) values (?,'MEMBER_PHONE_VERIFIED','member',?)",member,Long.toString(member));
        return Map.of("verified",true,"contact",status(member));
    }
}
