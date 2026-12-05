package com.fixops.member.service;

import com.fixops.member.model.*;
import com.fixops.member.repo.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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

class PasswordChangeSecurityTest {
    final Long id = 10L;
    final UUID sid = UUID.randomUUID(), otherSid = UUID.randomUUID();
    final MemberRepository members = mock(MemberRepository.class);
    final RefreshSessionRepository tokens = mock(RefreshSessionRepository.class);
    final AuthSessionRepository sessions = mock(AuthSessionRepository.class);
    final AuthSessionCache cache = mock(AuthSessionCache.class);
    final PasswordEncoder encoder = mock(PasswordEncoder.class);
    final Member member = new Member("test@example.invalid", "old-hash", "Test", true);
    final AuthSession first = new AuthSession(sid,id,Instant.now().plusSeconds(3600));
    final AuthSession second = new AuthSession(otherSid,id,first.expiresAt);
    final String old = "old-password-123", next = "new-password-456";
    AuthService auth;
    @BeforeEach void setup() {
        member.id = id;
        when(members.lockById(id)).thenReturn(Optional.of(member));
        when(sessions.lockActiveByMemberId(id)).thenReturn(List.of(first,second));
        when(tokens.findSessionIdByTokenHash(anyString())).thenReturn(Optional.of(sid));
        when(tokens.findByTokenHash(anyString())).thenReturn(Optional.of(new RefreshSession(UUID.randomUUID(),sid,id,"test-hash",first.expiresAt)));
        when(cache.isActive(sid,id)).thenReturn(true);
        when(encoder.matches(old,"old-hash")).thenReturn(true);
        when(encoder.encode(next)).thenReturn("new-hash");
        auth = new AuthService(members,mock(OrganizationMemberRepository.class),tokens,sessions,cache,encoder,mock(JwtEncoder.class),new TransactionTemplate(mock(PlatformTransactionManager.class)));
    }
    @Test void successRevokesAllSessions() {
        auth.changePassword(id,sid,"test-cookie",old,next);
        assertEquals("new-hash",member.passwordHash);
        assertTrue(first.revoked); assertTrue(second.revoked);
        verify(cache).revoke(sid); verify(cache).revoke(otherSid);
        verify(tokens).revokeByAuthSessionId(sid); verify(tokens).revokeByAuthSessionId(otherSid);
    }
    @Test void differentCookieCannotChangePassword() {
        when(tokens.findSessionIdByTokenHash(anyString())).thenReturn(Optional.of(otherSid));
        var error = assertThrows(ResponseStatusException.class,()->auth.changePassword(id,sid,"test-cookie",old,next));
        assertEquals("SESSION_SCOPE_DENIED",error.getReason());
        unchanged();
    }
    @Test void incorrectPasswordCannotChangePassword() {
        assertThrows(ResponseStatusException.class,()->auth.changePassword(id,sid,"test-cookie","wrong",next));
        unchanged();
    }
    @Test void inactiveSessionCannotChangePassword() {
        when(cache.isActive(sid,id)).thenReturn(false);
        var error = assertThrows(ResponseStatusException.class,()->auth.changePassword(id,sid,"test-cookie",old,next));
        assertEquals("SESSION_NOT_ACTIVE",error.getReason()); unchanged();
    }
    @Test void bcryptByteLimitIsEnforced() {
        assertThrows(ResponseStatusException.class,()->auth.changePassword(id,sid,"test-cookie",old,"가".repeat(25)));
        unchanged();
    }
    @Test void redisRevokeFailureIsNotSuccess() {
        doThrow(new RedisConnectionFailureException("test outage")).when(cache).revoke(sid);
        var error = assertThrows(ResponseStatusException.class,()->auth.changePassword(id,sid,"test-cookie",old,next));
        assertEquals("SESSION_STORE_UNAVAILABLE",error.getReason());
        verify(tokens,never()).revokeByAuthSessionId(any());
        // Mock objects cannot prove transactional rollback of the persistent member row.
    }
    private void unchanged() {
        assertEquals("old-hash",member.passwordHash); assertFalse(first.revoked); assertFalse(second.revoked);
        verify(cache,never()).revoke(any()); verify(tokens,never()).revokeByAuthSessionId(any());
    }
}
