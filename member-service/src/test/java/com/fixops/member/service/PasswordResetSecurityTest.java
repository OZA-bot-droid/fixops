package com.fixops.member.service;

import com.fixops.member.model.Member;
import com.fixops.member.repo.MemberRepository;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class PasswordResetSecurityTest {
    private static final String EMAIL = "test@example.com", CODE = "012345", TOKEN = "a".repeat(43), PASSWORD = "new-password-123";
    private static final String ELIGIBLE = "select count(*) from password_reset_tokens where member_id=? and token_hash=? and password_fingerprint=? and expires_at>now()";
    private static final String CHALLENGE = "select id from verification_challenges where member_id=? and purpose='PASSWORD_RESET' and consumed_at is null and expires_at>now() order by created_at desc limit 1";
    private static final String DELETE = "delete from password_reset_tokens where member_id=? and token_hash=? and password_fingerprint=? and expires_at>now()";
    private final MemberRepository members = mock(MemberRepository.class);
    private final JdbcTemplate db = mock(JdbcTemplate.class);
    private final PasswordEncoder encoder = mock(PasswordEncoder.class);
    private final VerificationDelivery delivery = mock(VerificationDelivery.class);
    private final AuthService auth = mock(AuthService.class);
    private final VerificationService verification = mock(VerificationService.class);
    private final PlatformTransactionManager manager = mock(PlatformTransactionManager.class);
    private final UUID challenge = UUID.randomUUID();
    private final Member member = new Member(EMAIL, "old-hash", "Test", true);
    private PasswordResetService service;
    private static String hash(String s) throws Exception {return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));}
    @BeforeEach void setup() throws Exception {
        member.id=1L;
        when(manager.getTransaction(any())).thenAnswer(i->new SimpleTransactionStatus());
        when(members.lockByEmail(EMAIL)).thenReturn(Optional.of(member));
        when(db.queryForList(CHALLENGE,1L)).thenReturn(List.of(Map.of("id",challenge)));
        when(db.queryForObject(ELIGIBLE,Long.class,1L,hash("challenge:"+challenge),hash("old-hash"))).thenReturn(1L);
        service=new PasswordResetService(members,db,new TransactionTemplate(manager),encoder,delivery,auth,verification);
    }
    @AfterEach void close(){service.shutdown();}
    @Test void wrongCodeCommitsAttemptInsteadOfRollingBack(){
        when(verification.consume(1L,"PASSWORD_RESET",challenge,CODE,EMAIL)).thenReturn(false);
        assertThrows(ResponseStatusException.class,()->service.verify(EMAIL,CODE));
        verify(verification).consume(1L,"PASSWORD_RESET",challenge,CODE,EMAIL);
        verify(manager).commit(any()); verify(manager,never()).rollback(any()); verifyNoInteractions(auth,encoder);
    }
    @Test void verifiedCodeIssuesOpaqueGrant() throws Exception {
        when(verification.consume(1L,"PASSWORD_RESET",challenge,CODE,EMAIL)).thenReturn(true);
        String grant=service.verify(EMAIL,CODE);
        assertTrue(grant.matches("[A-Za-z0-9_-]{43}"));
        verify(db).update("update password_reset_tokens set token_hash=?, expires_at=now()+interval '5 minutes' where member_id=?",hash("grant:"+grant),1L);
        verifyNoInteractions(auth,encoder);
    }
    @Test void absentOrExpiredChallengeCannotIssueGrant(){
        when(db.queryForList(CHALLENGE,1L)).thenReturn(List.of());
        assertThrows(ResponseStatusException.class,()->service.verify(EMAIL,CODE)); verifyNoInteractions(verification,auth);
    }
    @Test void unverifiedAccountRejected(){
        member.emailVerified=false;
        assertThrows(ResponseStatusException.class,()->service.verify(EMAIL,CODE)); verifyNoInteractions(db,verification,auth);
    }
    @Test void changedPasswordOrReissuedChallengeRejectsOldMarker() throws Exception {
        when(db.queryForObject(ELIGIBLE,Long.class,1L,hash("challenge:"+challenge),hash("old-hash"))).thenReturn(0L);
        assertThrows(ResponseStatusException.class,()->service.verify(EMAIL,CODE)); verifyNoInteractions(verification,auth);
    }
    @Test void missingGrantCannotChangePassword() throws Exception {
        when(db.update(DELETE,1L,hash("grant:"+TOKEN),hash("old-hash"))).thenReturn(0);
        assertThrows(ResponseStatusException.class,()->service.confirm(EMAIL,TOKEN,PASSWORD));
        assertEquals("old-hash",member.passwordHash); verifyNoInteractions(auth,encoder); verify(manager).rollback(any());
    }
    @Test void validGrantChangesPasswordAndRevokesSessions() throws Exception {
        when(db.update(DELETE,1L,hash("grant:"+TOKEN),hash("old-hash"))).thenReturn(1);
        when(encoder.encode(PASSWORD)).thenReturn("new-hash");
        service.confirm(EMAIL,TOKEN,PASSWORD);
        assertEquals("new-hash",member.passwordHash);
        var order=inOrder(members,auth,manager); order.verify(members).saveAndFlush(member); order.verify(auth).revokeMemberSessions(1L); order.verify(manager).commit(any());
    }
    @Test void revocationFailureRequestsRollback() throws Exception {
        when(db.update(DELETE,1L,hash("grant:"+TOKEN),hash("old-hash"))).thenReturn(1);
        when(encoder.encode(PASSWORD)).thenReturn("new-hash");
        doThrow(new IllegalStateException("test outage")).when(auth).revokeMemberSessions(1L);
        assertThrows(IllegalStateException.class,()->service.confirm(EMAIL,TOKEN,PASSWORD)); verify(manager).rollback(any()); verify(manager,never()).commit(any());
    }
    @Test void tooManyUtf8BytesRejected(){
        assertThrows(ResponseStatusException.class,()->service.confirm(EMAIL,TOKEN,"가".repeat(25))); verifyNoInteractions(members,db,encoder,auth);
    }
}
