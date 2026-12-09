package com.fixops.member.service;
import com.fixops.member.model.*;
import com.fixops.member.repo.*;
import org.junit.jupiter.api.*;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import java.time.Instant;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class SessionManagementSecurityTest {
    final Long id=10L;
    final UUID sid=UUID.randomUUID(), other=UUID.randomUUID(), third=UUID.randomUUID();
    final MemberRepository members=mock(MemberRepository.class);
    final RefreshSessionRepository tokens=mock(RefreshSessionRepository.class);
    final AuthSessionRepository sessions=mock(AuthSessionRepository.class);
    final AuthSessionCache cache=mock(AuthSessionCache.class);
    final Member member=new Member("test@example.invalid","hash","Test",true);
    final AuthSession current=new AuthSession(sid,id,Instant.now().plusSeconds(3600));
    final AuthSession target=new AuthSession(other,id,current.expiresAt);
    final AuthSession extra=new AuthSession(third,id,current.expiresAt);
    AuthService auth;
    @BeforeEach void setup(){
        member.id=id;
        when(members.lockById(id)).thenReturn(Optional.of(member));
        when(sessions.lockActiveByMemberId(id)).thenReturn(List.of(current,target,extra));
        when(tokens.findSessionIdByTokenHash(anyString())).thenReturn(Optional.of(sid));
        when(tokens.findByTokenHash(anyString())).thenReturn(Optional.of(new RefreshSession(UUID.randomUUID(),sid,id,"hash",current.expiresAt)));
        when(cache.isActive(sid,id)).thenReturn(true);
        auth=new AuthService(members,mock(OrganizationMemberRepository.class),tokens,sessions,cache,mock(PasswordEncoder.class),mock(JwtEncoder.class),new TransactionTemplate(mock(PlatformTransactionManager.class)));
    }
    void query(){when(sessions.findByMemberIdAndRevokedFalseAndExpiresAtAfterOrderByCreatedAtDescIdAsc(eq(id),any(Instant.class))).thenReturn(List.of(target,current,extra));}
    void reason(String expected,org.junit.jupiter.api.function.Executable call){assertEquals(expected,assertThrows(ResponseStatusException.class,call).getReason());}
    void noRevocation(){verify(cache,never()).revoke(any());verify(tokens,never()).revokeByAuthSessionId(any());assertFalse(current.revoked);assertFalse(target.revoked);}
    @Test void listFiltersRedisAndSortsCurrentFirst(){query();when(cache.isActive(other,id)).thenReturn(true);current.deviceLabel="Windows · Chrome";var rows=auth.listActiveSessions(id,sid);assertEquals(List.of(sid,other),rows.stream().map(AuthService.SessionView::sessionId).toList());assertTrue(rows.getFirst().current());assertFalse(rows.getLast().current());assertEquals(current.deviceLabel,rows.getFirst().deviceLabel());assertNull(rows.getFirst().lastRefreshedAt());}
    @Test void listRequiresActiveCurrent(){query();when(cache.isActive(sid,id)).thenReturn(false);reason("SESSION_NOT_ACTIVE",()->auth.listActiveSessions(id,sid));}
    @Test void listRedisFailure(){query();when(cache.isActive(other,id)).thenThrow(new RedisConnectionFailureException("test"));reason("SESSION_STORE_UNAVAILABLE",()->auth.listActiveSessions(id,sid));}
    @Test void revokeOneProtectsOtherSessions(){assertEquals(other,auth.revokeOtherSession(id,sid,"cookie",other));assertTrue(target.revoked);assertNotNull(target.revokedAt);assertFalse(current.revoked);assertFalse(extra.revoked);verify(cache).revoke(other);verify(tokens).revokeByAuthSessionId(other);verify(cache,never()).revoke(sid);verify(tokens,never()).revokeByAuthSessionId(third);}
    @Test void revokeOthersSkipsCurrentAndExpired(){extra.expiresAt=Instant.now().minusSeconds(1);assertEquals(List.of(other),auth.revokeOtherSessions(id,sid,"cookie"));assertFalse(current.revoked);assertFalse(extra.revoked);assertTrue(target.revoked);verify(cache,never()).revoke(sid);verify(cache,never()).revoke(third);}
    @Test void revokeOthersNoTargets(){when(sessions.lockActiveByMemberId(id)).thenReturn(List.of(current));assertTrue(auth.revokeOtherSessions(id,sid,"cookie").isEmpty());noRevocation();}
    @Test void currentCannotBeTarget(){reason("INVALID_INPUT",()->auth.revokeOtherSession(id,sid,"cookie",sid));noRevocation();}
    @Test void unknownOrForeignTarget(){reason("RESOURCE_NOT_FOUND",()->auth.revokeOtherSession(id,sid,"cookie",UUID.randomUUID()));noRevocation();}
    @Test void expiredTarget(){target.expiresAt=Instant.now().minusSeconds(1);reason("RESOURCE_NOT_FOUND",()->auth.revokeOtherSession(id,sid,"cookie",other));noRevocation();}
    @Test void cookieMismatch(){when(tokens.findSessionIdByTokenHash(anyString())).thenReturn(Optional.of(other));reason("SESSION_SCOPE_DENIED",()->auth.revokeOtherSession(id,sid,"cookie",other));noRevocation();}
    @Test void missingCookie(){reason("REFRESH_COOKIE_MISSING",()->auth.revokeOtherSessions(id,sid,null));noRevocation();}
    @Test void inactiveRequester(){when(cache.isActive(sid,id)).thenReturn(false);reason("SESSION_NOT_ACTIVE",()->auth.revokeOtherSessions(id,sid,"cookie"));noRevocation();}
    @Test void missingMember(){when(members.lockById(id)).thenReturn(Optional.empty());reason("INVALID_SESSION",()->auth.revokeOtherSessions(id,sid,"cookie"));noRevocation();}
    @Test void redisDeleteFailure(){doThrow(new RedisConnectionFailureException("test")).when(cache).revoke(other);reason("SESSION_STORE_UNAVAILABLE",()->auth.revokeOtherSession(id,sid,"cookie",other));assertFalse(target.revoked);verify(tokens,never()).revokeByAuthSessionId(any());}
    @Test void locksMemberBeforeSessionsAndCookie(){auth.revokeOtherSession(id,sid,"cookie",other);var order=inOrder(members,sessions,tokens);order.verify(members).lockById(id);order.verify(sessions).lockActiveByMemberId(id);order.verify(tokens).findSessionIdByTokenHash(anyString());order.verify(tokens).findByTokenHash(anyString());}
    @Test void authorizationChangeRevokesEverySessionAndRefreshToken(){
        auth.revokeMemberSessions(id);
        for(AuthSession session:List.of(current,target,extra)){
            assertTrue(session.revoked);assertNotNull(session.revokedAt);
            verify(cache).revoke(session.id);verify(tokens).revokeByAuthSessionId(session.id);
        }
    }
    @Test void authorizationChangeRedisFailureStopsBeforeDbRevocation(){
        doThrow(new RedisConnectionFailureException("test")).when(cache).revoke(sid);
        reason("SESSION_STORE_UNAVAILABLE",()->auth.revokeMemberSessions(id));
        assertFalse(current.revoked);assertFalse(target.revoked);assertFalse(extra.revoked);
        verify(tokens,never()).revokeByAuthSessionId(any());
        verify(cache,never()).revoke(other);
    }
}
