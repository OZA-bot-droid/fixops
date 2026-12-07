package com.fixops.member.service;
import com.fixops.member.security.RosterCrypto;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
class MemberPhoneSecurityTest {
    private static final long MEMBER=7L;
    private static final String PHONE="01012345678", PASSWORD="current-password", CODE="012345";
    private final UUID sid=UUID.randomUUID(), challenge=UUID.randomUUID();
    private final JdbcTemplate db=mock(JdbcTemplate.class);
    private final VerificationService otp=mock(VerificationService.class);
    private final VerificationDelivery delivery=mock(VerificationDelivery.class);
    private final PasswordEncoder passwords=mock(PasswordEncoder.class);
    private final AuthSessionCache sessions=mock(AuthSessionCache.class);
    private final RequestRateLimiter limiter=mock(RequestRateLimiter.class);
    private final MemberPhoneService service=new MemberPhoneService(db,otp,delivery,new RosterCrypto("",""),passwords,sessions,limiter,Base64.getEncoder().encodeToString(new byte[32]));
    private void authorized(){
        when(db.queryForList(startsWith("select password_hash,email_verified"),eq(MEMBER))).thenReturn(List.of(Map.of("password_hash","hash","email_verified",true)));
        when(db.queryForList(startsWith("select id from auth_sessions"),eq(sid),eq(MEMBER))).thenReturn(List.of(Map.of("id",sid)));
        when(sessions.isActive(sid,MEMBER)).thenReturn(true);
        when(passwords.matches(PASSWORD,"hash")).thenReturn(true);
        when(delivery.residentSmsEnabled()).thenReturn(true);
    }
    @Test void unverifiedMemberCannotRequest(){when(db.queryForList(startsWith("select password_hash,email_verified"),eq(MEMBER))).thenReturn(List.of(Map.of("email_verified",false)));assertEquals(403,assertThrows(ResponseStatusException.class,()->service.request(MEMBER,sid,PHONE,PASSWORD)).getStatusCode().value());verifyNoInteractions(otp);}
    @Test void wrongPasswordCannotRequest(){authorized();when(passwords.matches(PASSWORD,"hash")).thenReturn(false);assertEquals(400,assertThrows(ResponseStatusException.class,()->service.request(MEMBER,sid,PHONE,PASSWORD)).getStatusCode().value());verifyNoInteractions(otp);}
    @Test void revokedSessionCannotRequest(){authorized();when(sessions.isActive(sid,MEMBER)).thenReturn(false);assertEquals(401,assertThrows(ResponseStatusException.class,()->service.request(MEMBER,sid,PHONE,PASSWORD)).getStatusCode().value());verifyNoInteractions(otp);}
    @Test void invalidOtpReturnsNormallyWithoutWritingContact(){authorized();assertEquals(Map.of("verified",false),service.verify(MEMBER,sid,PHONE,PASSWORD,challenge,CODE));verify(otp).consume(MEMBER,"MEMBER_PHONE",challenge,CODE,PHONE);verify(db,never()).update(startsWith("insert into member_phone_contacts"),anyLong(),anyString(),anyString(),anyString());}
    @Test void duplicateContactRejected(){authorized();when(otp.consume(MEMBER,"MEMBER_PHONE",challenge,CODE,PHONE)).thenReturn(true);when(db.queryForObject(startsWith("select exists(select 1 from member_phone_contacts"),eq(Boolean.class),eq(service.lookup(PHONE)),eq("SMS"),eq(MEMBER))).thenReturn(true);assertEquals(false,service.verify(MEMBER,sid,PHONE,PASSWORD,challenge,CODE).get("verified"));verify(db,never()).update(startsWith("insert into member_phone_contacts"),anyLong(),anyString(),anyString(),anyString());}
    @Test void demoCannotOverwriteRealContactWhenSqlRejects(){authorized();when(delivery.mock("MEMBER_PHONE")).thenReturn(true);when(otp.consume(MEMBER,"MEMBER_PHONE_DEMO",challenge,CODE,PHONE)).thenReturn(true);assertEquals(false,service.verify(MEMBER,sid,PHONE,PASSWORD,challenge,CODE).get("verified"));verify(db).update(contains("where member_phone_contacts.verification_mode<>'SMS'"),eq(MEMBER),eq(service.lookup(PHONE)),eq("5678"),eq("DEMO"));}
    @Test void successfulSmsRegistrationReturnsMaskedStatus(){authorized();when(otp.consume(MEMBER,"MEMBER_PHONE",challenge,CODE,PHONE)).thenReturn(true);when(db.update(startsWith("insert into member_phone_contacts"),eq(MEMBER),eq(service.lookup(PHONE)),eq("5678"),eq("SMS"))).thenReturn(1);when(db.queryForList(startsWith("select phone_last4,verification_mode"),eq(MEMBER))).thenReturn(List.of(Map.of("phone_last4","5678","verification_mode","SMS")));assertEquals(Map.of("verified",true,"contact",Map.of("registered",true,"maskedPhone","***-****-5678","verificationMode","SMS")),service.verify(MEMBER,sid,PHONE,PASSWORD,challenge,CODE));verify(db).update(startsWith("insert into audit_logs"),eq(MEMBER),eq("7"));}
    @Test void demoRequestExposesCodeOnlyInDemo(){authorized();when(delivery.mock("MEMBER_PHONE")).thenReturn(true);when(otp.issue(MEMBER,"MEMBER_PHONE_DEMO",PHONE)).thenReturn(new VerificationService.Issued(challenge,CODE));assertEquals(Map.of("challengeId",challenge,"demoCode",CODE),service.request(MEMBER,sid,PHONE,PASSWORD));}
    @Test void smsRequestNeverReturnsDemoCode(){authorized();when(otp.issue(MEMBER,"MEMBER_PHONE",PHONE)).thenReturn(new VerificationService.Issued(challenge,CODE));assertEquals(Map.of("challengeId",challenge),service.request(MEMBER,sid,PHONE,PASSWORD));}
    @Test void lookupIsStableAndNotPlaintext(){String hash=service.lookup(PHONE);assertTrue(hash.matches("[a-f0-9]{64}"));assertEquals(hash,service.lookup(PHONE));assertNotEquals(hash,service.lookup("01012345679"));}
}
