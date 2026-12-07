package com.fixops.member.service;

import com.fixops.member.security.RosterCrypto;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;

@Service
public class EmailFindService {
    private static final Logger log=LoggerFactory.getLogger(EmailFindService.class);
    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final MemberPhoneService phones;
    private final RosterCrypto crypto;
    private final VerificationDelivery delivery;
    private final RequestRateLimiter limiter;
    private final String secret;
    private final SecureRandom random=new SecureRandom();
    private final ThreadPoolExecutor sender=new ThreadPoolExecutor(1,1,0,TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(64),r->{Thread t=new Thread(r,"email-find-sms");t.setDaemon(true);return t;});
    public EmailFindService(JdbcTemplate db,TransactionTemplate tx,MemberPhoneService phones,RosterCrypto crypto,
        VerificationDelivery delivery,RequestRateLimiter limiter,@Value("${fixops.verification.hash-key:}") String secret){
        this.db=db;this.tx=tx;this.phones=phones;this.crypto=crypto;this.delivery=delivery;this.limiter=limiter;this.secret=secret;
    }
    @PreDestroy void close(){sender.shutdownNow();}
    private ResponseStatusException invalid(){return new ResponseStatusException(HttpStatus.BAD_REQUEST,"INVALID_INPUT");}
    private ResponseStatusException unavailable(){return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"DEPENDENCY_UNAVAILABLE");}
    private String normalize(String raw){try{return crypto.normalize(raw);}catch(IllegalArgumentException ex){throw invalid();}}
    private String mode(){if(!delivery.residentSmsEnabled())throw unavailable();return delivery.mock("EMAIL_FIND")?"DEMO":"SMS";}
    private String hash(UUID id,String code){
        try{
            byte[] key=Base64.getDecoder().decode(secret);if(key.length!=32)throw new IllegalArgumentException();
            Mac mac=Mac.getInstance("HmacSHA256");mac.init(new SecretKeySpec(key,"HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(("email-find-code:"+id+":"+code).getBytes(StandardCharsets.UTF_8)));
        }catch(GeneralSecurityException|IllegalArgumentException ex){throw unavailable();}
    }
    public Map<String,Object> request(String phone){
        String normalized=normalize(phone),lookup=phones.lookup(normalized),mode=mode();
        limiter.check("email-find-request-global","all",60,60);
        limiter.check("email-find-request-minute",lookup,1,60);
        limiter.check("email-find-request-hour",lookup,5,3600);
        UUID id=UUID.randomUUID();String code=String.format(Locale.ROOT,"%06d",random.nextInt(1_000_000));
        // Mock checks the existing demo allowlist regardless of account existence.
        if("DEMO".equals(mode))delivery.send("EMAIL_FIND_DEMO",normalized,code);
        tx.executeWithoutResult(status->{
            db.queryForList("select pg_advisory_xact_lock(hashtextextended(?,0))","email-find:"+mode+":"+lookup);
            db.update("update email_find_challenges set consumed_at=now() where phone_lookup_hmac=? and verification_mode=? and consumed_at is null",lookup,mode);
            db.update("insert into email_find_challenges(id,phone_lookup_hmac,verification_mode,code_hash,expires_at) values (?,?,?,?,now()+interval '5 minutes')",id,lookup,mode,hash(id,code));
        });
        // Never query member existence in the HTTP request path. Delivery only after commit.
        if("SMS".equals(mode)){
            try{sender.execute(()->deliverIfRegistered(id,lookup,normalized,code));}
            catch(RejectedExecutionException ex){log.warn("Email find SMS queue full");}
        }
        var result=new LinkedHashMap<String,Object>();result.put("challengeId",id);result.put("expiresInSeconds",300);
        if("DEMO".equals(mode))result.put("demoCode",code);
        return result;
    }
    private void deliverIfRegistered(UUID id,String lookup,String phone,String code){
        try{
            boolean eligible=Boolean.TRUE.equals(db.queryForObject("""
                select exists(select 1 from email_find_challenges c join member_phone_contacts p
                  on p.phone_lookup_hmac=c.phone_lookup_hmac and p.verification_mode=c.verification_mode
                  join members m on m.id=p.member_id
                  where c.id=? and c.phone_lookup_hmac=? and c.verification_mode='SMS'
                    and c.consumed_at is null and c.expires_at>now() and p.verified_at<=c.created_at and m.email_verified=true)
                """,Boolean.class,id,lookup));
            if(eligible)delivery.send("EMAIL_FIND",phone,code);
        }catch(RuntimeException ex){log.warn("Email find SMS delivery failed: {}",ex.getClass().getSimpleName());}
    }
    @Transactional
    public Map<String,Object> verify(String name,String phone,UUID id,String code){
        String lookup=phones.lookup(normalize(phone)),mode=mode();
        limiter.check("email-find-verify-global","all",120,60);
        limiter.check("email-find-verify-phone",lookup,10,300);
        limiter.check("email-find-verify-hour",lookup,30,3600);
        var rows=db.queryForList("""
            select code_hash,attempts from email_find_challenges where id=? and phone_lookup_hmac=?
            and verification_mode=? and consumed_at is null and expires_at>now() for update
            """,id,lookup,mode);
        if(rows.isEmpty()||((Number)rows.getFirst().get("attempts")).intValue()>=5)return failure();
        String stored=(String)rows.getFirst().get("code_hash");
        if(!MessageDigest.isEqual(stored.getBytes(StandardCharsets.US_ASCII),hash(id,code).getBytes(StandardCharsets.US_ASCII))){
            db.update("update email_find_challenges set attempts=attempts+1 where id=?",id);return failure();
        }
        // Correct code is one-use even when no member or name matches. Return normally to commit.
        db.update("update email_find_challenges set consumed_at=now() where id=?",id);
        var emails=db.queryForList("""
            select m.email from member_phone_contacts p join members m on m.id=p.member_id
            join email_find_challenges c on c.id=? and c.phone_lookup_hmac=p.phone_lookup_hmac
               and c.verification_mode=p.verification_mode
            where p.phone_lookup_hmac=? and p.verification_mode=? and p.verified_at<=c.created_at
              and m.email_verified=true and btrim(m.display_name)=?
            """,String.class,id,lookup,mode,name.trim());
        if(emails.size()!=1)return failure();
        return Map.of("verified",true,"maskedEmail",mask(emails.getFirst()));
    }
    private Map<String,Object> failure(){return Map.of("verified",false);}
    static String mask(String email){
        int at=email.lastIndexOf('@');if(at<1||at==email.length()-1)return "****";
        String local=email.substring(0,at);int length=local.codePointCount(0,local.length());
        int visible=Math.min(3,Math.max(0,length-1));
        return local.substring(0,local.offsetByCodePoints(0,visible))+"****"+email.substring(at);
    }
}
