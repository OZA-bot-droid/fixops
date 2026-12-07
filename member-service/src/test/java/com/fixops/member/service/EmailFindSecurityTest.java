package com.fixops.member.service;

import com.fixops.member.security.RosterCrypto;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class EmailFindSecurityTest {
    private static final String PHONE="01012345678", LOOKUP="a".repeat(64), CODE="012345";
    private final UUID id=UUID.randomUUID();
    private final byte[] key=new byte[32];
    private final JdbcTemplate db=mock(JdbcTemplate.class);
    private final TransactionTemplate tx=mock(TransactionTemplate.class);
    private final MemberPhoneService phones=mock(MemberPhoneService.class);
    private final VerificationDelivery delivery=mock(VerificationDelivery.class);
    private final RequestRateLimiter limiter=mock(RequestRateLimiter.class);
    private final EmailFindService service=new EmailFindService(db,tx,phones,new RosterCrypto("",""),delivery,limiter,Base64.getEncoder().encodeToString(key));
    @BeforeEach void setup(){when(phones.lookup(PHONE)).thenReturn(LOOKUP); when(delivery.residentSmsEnabled()).thenReturn(true);}
    @AfterEach void close(){service.close();}
    private String hash() throws Exception {
        Mac mac=Mac.getInstance("HmacSHA256");mac.init(new SecretKeySpec(key,"HmacSHA256"));
        return HexFormat.of().formatHex(mac.doFinal(("email-find-code:"+id+":"+CODE).getBytes(StandardCharsets.UTF_8)));
    }
    private void challenge(int attempts,String mode) throws Exception {
        when(db.queryForList(startsWith("select code_hash,attempts from email_find_challenges"),eq(id),eq(LOOKUP),eq(mode)))
            .thenReturn(List.of(Map.of("attempts",attempts,"code_hash",hash())));
    }
    private void email(String mode,List<String> emails){
        when(db.queryForList(startsWith("select m.email from member_phone_contacts"),eq(String.class),eq(id),eq(LOOKUP),eq(mode),eq("Tester"))).thenReturn(emails);
    }
    @Test void missingOrExpiredChallengeDoesNotDiscloseEmail(){assertEquals(Map.of("verified",false),service.verify("Tester",PHONE,id,CODE));verify(db,never()).update(anyString(),any(UUID.class));}
    @Test void fifthFailureLocksChallenge() throws Exception {challenge(5,"SMS");assertEquals(false,service.verify("Tester",PHONE,id,CODE).get("verified"));verify(db,never()).update(anyString(),eq(id));}
    @Test void wrongCodeIncrementsAttempts() throws Exception {challenge(4,"SMS");assertEquals(false,service.verify("Tester",PHONE,id,"999999").get("verified"));verify(db).update("update email_find_challenges set attempts=attempts+1 where id=?",id);}
    @Test void correctCodeReturnsOnlyMaskedEmail() throws Exception {challenge(0,"SMS");email("SMS",List.of("tester@example.com"));assertEquals(Map.of("verified",true,"maskedEmail","tes****@example.com"),service.verify(" Tester ",PHONE,id,CODE));verify(db).update("update email_find_challenges set consumed_at=now() where id=?",id);}
    @Test void unmatchedNameConsumesCorrectCode() throws Exception {challenge(0,"SMS");email("SMS",List.of());assertEquals(false,service.verify("Tester",PHONE,id,CODE).get("verified"));verify(db).update("update email_find_challenges set consumed_at=now() where id=?",id);}
    @Test void ambiguousMatchFailsClosed() throws Exception {challenge(0,"SMS");email("SMS",List.of("a@example.com","b@example.com"));assertEquals(false,service.verify("Tester",PHONE,id,CODE).get("verified"));}
    @Test void demoDoesNotUseSmsChallenge() throws Exception {challenge(0,"SMS");when(delivery.mock("EMAIL_FIND")).thenReturn(true);assertEquals(false,service.verify("Tester",PHONE,id,CODE).get("verified"));verify(db).queryForList(startsWith("select code_hash,attempts"),eq(id),eq(LOOKUP),eq("DEMO"));}
    @Test void demoUsesDemoContactsOnly() throws Exception {when(delivery.mock("EMAIL_FIND")).thenReturn(true);challenge(0,"DEMO");email("DEMO",List.of("demo@example.com"));assertEquals("dem****@example.com",service.verify("Tester",PHONE,id,CODE).get("maskedEmail"));}
    @Test void disabledProviderFailsClosed(){when(delivery.residentSmsEnabled()).thenReturn(false);assertEquals(503,assertThrows(ResponseStatusException.class,()->service.request(PHONE)).getStatusCode().value());verifyNoInteractions(db,tx);}
    @Test void requestRateLimitPreventsChallenge(){doThrow(new ResponseStatusException(org.springframework.http.HttpStatus.TOO_MANY_REQUESTS)).when(limiter).check("email-find-request-minute",LOOKUP,1,60);assertEquals(429,assertThrows(ResponseStatusException.class,()->service.request(PHONE)).getStatusCode().value());verifyNoInteractions(db,tx);}
    @Test void demoRequestReturnsCodeWithoutAccountLookup(){
        when(delivery.mock("EMAIL_FIND")).thenReturn(true);
        doAnswer(invocation->{java.util.function.Consumer<org.springframework.transaction.TransactionStatus> action=invocation.getArgument(0);action.accept(mock(org.springframework.transaction.TransactionStatus.class));return null;}).when(tx).executeWithoutResult(any());
        var r=service.request(PHONE);String code=(String)r.get("demoCode");
        assertTrue(code.matches("[0-9]{6}"));assertEquals(300,r.get("expiresInSeconds"));
        verify(delivery).send("EMAIL_FIND_DEMO",PHONE,code);
        verify(db).update(startsWith("update email_find_challenges set consumed_at"),eq(LOOKUP),eq("DEMO"));
        verify(db).update(startsWith("insert into email_find_challenges"),eq(r.get("challengeId")),eq(LOOKUP),eq("DEMO"),matches("[a-f0-9]{64}"));
        verify(db,never()).queryForObject(anyString(),eq(Boolean.class),any(),any());
    }
    @Test void maskingPreservesAtLeastOneHiddenCharacter(){assertEquals("****@example.com",EmailFindService.mask("a@example.com"));assertEquals("a****@example.com",EmailFindService.mask("ab@example.com"));assertEquals("****",EmailFindService.mask("invalid"));}
}
