package com.fixops.member.service;

import com.fixops.member.model.AuthSession;
import com.fixops.member.model.Member;
import com.fixops.member.model.RefreshSession;
import com.fixops.member.repo.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class DefaultHouseholdAuthenticationTest {
    private final Long memberId = 5L;
    private final UUID sid = UUID.randomUUID();
    private final Member member = new Member(null, "hash", "101-1001", false);
    private final AuthSession session = new AuthSession(sid, memberId, Instant.now().plusSeconds(3600));
    private final RefreshSession refresh = new RefreshSession(UUID.randomUUID(), sid, memberId, "test-hash", Instant.now().plusSeconds(3600));
    private final MemberRepository members = mock(MemberRepository.class);
    private final OrganizationMemberRepository memberships = mock(OrganizationMemberRepository.class);
    private final RefreshSessionRepository tokens = mock(RefreshSessionRepository.class);
    private final AuthSessionRepository sessions = mock(AuthSessionRepository.class);
    private final AuthSessionCache cache = mock(AuthSessionCache.class);
    private final PasswordEncoder passwords = mock(PasswordEncoder.class);
    private final JwtEncoder encoder = mock(JwtEncoder.class);
    private final HouseholdAuthorizationService households = mock(HouseholdAuthorizationService.class);
    private final PlatformTransactionManager tx = mock(PlatformTransactionManager.class);
    private AuthService auth;

    @BeforeEach void setup() {
        member.id = memberId;
        member.accountType = "HOUSEHOLD";
        member.loginId = "hh-101-1001";
        session.occupancyVersion = 2L;
        when(tx.getTransaction(any())).thenAnswer(inv -> new SimpleTransactionStatus());
        auth = new AuthService(members, memberships, tokens, sessions, cache, passwords, encoder, new TransactionTemplate(tx));
        ReflectionTestUtils.setField(auth, "householdAuthorization", households);
        when(households.displayName(any())).thenReturn(Optional.of("테스트 아파트"));
        ReflectionTestUtils.setField(auth, "issuer", "fixops-auth");
        ReflectionTestUtils.setField(auth, "audience", "fixops-api");
        ReflectionTestUtils.setField(auth, "accessMinutes", 15);
        ReflectionTestUtils.setField(auth, "refreshDays", 7);
    }

    private HouseholdAuthorizationService.Scope scope() {
        return new HouseholdAuthorizationService.Scope(memberId, 6L, 7L, 8L, 9L, 2L);
    }
    private void refreshFixture() {
        when(tokens.findSessionIdByTokenHash(anyString())).thenReturn(Optional.of(sid));
        when(sessions.findOccupancyVersion(sid)).thenReturn(Optional.of(2L));
        when(sessions.findOwnerId(sid)).thenReturn(Optional.of(memberId));
        when(sessions.lockById(sid)).thenReturn(Optional.of(session));
        when(members.lockById(memberId)).thenReturn(Optional.of(member));
        when(tokens.findByTokenHash(anyString())).thenReturn(Optional.of(refresh));
    }
    private void tokenFixture() {
        when(memberships.findActiveScopes(memberId)).thenReturn(List.of(Map.of("role", "USER", "organizationKind", "BUILDING", "organizationId", 7L, "membershipId", 6L)));
        when(encoder.encode(any(JwtEncoderParameters.class))).thenAnswer(inv -> {
            JwtEncoderParameters p = inv.getArgument(0);
            return new Jwt("test-access", Instant.now(), Instant.now().plusSeconds(900), Map.of("alg", "RS256"), p.getClaims().getClaims());
        });
    }

    @Test void activeHouseholdLoginWorksWithoutRolloutFlag() {
        tokenFixture();
        when(members.lockHouseholdByLoginId(member.loginId)).thenReturn(Optional.of(member));
        when(members.lockById(memberId)).thenReturn(Optional.of(member));
        when(passwords.matches("test-password", member.passwordHash)).thenReturn(true);
        when(households.current(memberId)).thenReturn(scope());
        when(households.requireSession(eq(memberId), any(UUID.class), eq(2L))).thenReturn(scope());
        var stored = new java.util.concurrent.atomic.AtomicReference<AuthSession>();
        when(sessions.saveAndFlush(any(AuthSession.class))).thenAnswer(inv -> {
            AuthSession value = inv.getArgument(0); stored.set(value); return value;
        });
        when(sessions.lockById(any(UUID.class))).thenAnswer(inv -> Optional.ofNullable(stored.get()));
        var result = auth.loginHousehold(member.loginId, "test-password", null);
        assertEquals("HOUSEHOLD", result.member().get("accountType"));
        assertEquals(2L, result.member().get("occupancyVersion"));
        assertEquals(Map.of("organizationId", 7L, "complexId", 8L, "locationId", 9L, "complexName", "테스트 아파트"), result.member().get("householdScope"));
        verify(encoder).encode(argThat(p -> !p.getClaims().getClaims().containsKey("complexName") && !p.getClaims().getClaims().containsKey("householdScope")));
        verify(cache).activateHousehold(eq(result.sessionId()), eq(memberId), eq(2L), any(Instant.class));
        verify(cache, never()).activate(any(), anyLong(), any());
    }

    @Test void unactivatedHouseholdCannotLogin() {
        member.mustChangePassword = true;
        when(members.lockHouseholdByLoginId(member.loginId)).thenReturn(Optional.of(member));
        assertEquals(HttpStatus.UNAUTHORIZED, assertThrows(ResponseStatusException.class,
                () -> auth.loginHousehold(member.loginId, "test-password", null)).getStatusCode());
        verifyNoInteractions(cache, encoder, households);
    }

    @Test void refreshUsesStoredOccupancyAndRotatesHouseholdToken() {
        refreshFixture(); tokenFixture();
        when(households.requireSession(memberId, sid, 2L)).thenReturn(scope());
        when(cache.isHouseholdActive(sid, memberId, 2L)).thenReturn(true);
        var result = auth.refresh("test-cookie", sid, memberId);
        assertEquals(sid, result.sessionId());
        assertEquals(2L, result.member().get("occupancyVersion"));
        assertEquals(Map.of("organizationId", 7L, "complexId", 8L, "locationId", 9L, "complexName", "테스트 아파트"), result.member().get("householdScope"));
        verify(encoder).encode(argThat(p -> !p.getClaims().getClaims().containsKey("complexName") && !p.getClaims().getClaims().containsKey("householdScope")));
        assertTrue(refresh.revoked);
        verify(tokens).saveAndFlush(refresh);
        verify(cache, never()).isActive(sid, memberId);
    }

    @Test void missingDisplayNameDoesNotChangeHouseholdScope() {
        refreshFixture(); tokenFixture();
        when(households.requireSession(memberId, sid, 2L)).thenReturn(scope());
        when(households.displayName(scope())).thenReturn(Optional.empty());
        when(cache.isHouseholdActive(sid, memberId, 2L)).thenReturn(true);
        var result = auth.refresh("test-cookie", sid, memberId);
        assertEquals(Map.of("organizationId", 7L, "complexId", 8L, "locationId", 9L), result.member().get("householdScope"));
    }

    @Test void staleOccupancyRefreshFailsBeforeRotation() {
        refreshFixture();
        when(households.requireSession(memberId, sid, 2L)).thenThrow(new ResponseStatusException(HttpStatus.FORBIDDEN, "ORG_ACCESS_DENIED"));
        assertThrows(ResponseStatusException.class, () -> auth.refresh("test-cookie", sid, memberId));
        assertFalse(refresh.revoked);
        verify(tokens, never()).saveAndFlush(any());
        verifyNoInteractions(cache, encoder);
    }

    @Test void crossSessionRefreshFailsBeforeRotation() {
        refreshFixture();
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class,
                () -> auth.refresh("test-cookie", UUID.randomUUID(), memberId)).getStatusCode());
        assertFalse(refresh.revoked);
        verify(tokens, never()).saveAndFlush(any());
        verifyNoInteractions(cache, encoder, households);
    }
}
