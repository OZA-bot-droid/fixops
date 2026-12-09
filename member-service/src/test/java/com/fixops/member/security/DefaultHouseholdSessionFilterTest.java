package com.fixops.member.security;

import com.fixops.member.service.AuthSessionCache;
import com.fixops.member.service.HouseholdAuthorizationService;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DefaultHouseholdSessionFilterTest {
    private final UUID sid = UUID.randomUUID();
    private final AuthSessionCache cache = mock(AuthSessionCache.class);
    private final HouseholdAuthorizationService households = mock(HouseholdAuthorizationService.class);
    private final MemberSessionFilter filter = new MemberSessionFilter(cache, households);
    private final FilterChain chain = mock(FilterChain.class);

    @BeforeEach void authenticate() {
        var jwt = Jwt.withTokenValue("test-only").header("alg", "RS256").subject("5")
                .claim("sid", sid.toString()).claim("account_type", "HOUSEHOLD")
                .claim("platform_admin", false).claim("occupancy_version", 2L).build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt, List.of(), "5"));
    }
    @AfterEach void clear() { SecurityContextHolder.clearContext(); }

    @Test void allowedRouteChecksRedisAndCurrentOccupancy() throws Exception {
        when(cache.isHouseholdActive(sid, 5L, 2L)).thenReturn(true);
        when(households.requireSession(5L, sid, 2L)).thenReturn(new HouseholdAuthorizationService.Scope(5, 6, 7, 8, 9, 2));
        var request = new MockHttpServletRequest("GET", "/members/me");
        var response = new MockHttpServletResponse();
        filter.doFilterInternal(request, response, chain);
        verify(cache).isHouseholdActive(sid, 5L, 2L);
        verify(households).requireSession(5L, sid, 2L);
        verify(chain).doFilter(request, response);
    }

    @Test void managementRouteRemainsBlocked() throws Exception {
        var response = new MockHttpServletResponse();
        filter.doFilterInternal(new MockHttpServletRequest("GET", "/organizations"), response, chain);
        assertEquals(401, response.getStatus());
        verifyNoInteractions(cache, households, chain);
    }

    @Test void staleOccupancyCannotPassEvenWithRedisKey() throws Exception {
        when(cache.isHouseholdActive(sid, 5L, 2L)).thenReturn(true);
        when(households.requireSession(5L, sid, 2L)).thenThrow(new ResponseStatusException(HttpStatus.FORBIDDEN, "ORG_ACCESS_DENIED"));
        var response = new MockHttpServletResponse();
        filter.doFilterInternal(new MockHttpServletRequest("GET", "/members/me"), response, chain);
        assertEquals(401, response.getStatus());
        verifyNoInteractions(chain);
        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test void redisOutageCannotPass() throws Exception {
        when(cache.isHouseholdActive(sid, 5L, 2L)).thenThrow(new RedisConnectionFailureException("test outage"));
        var response = new MockHttpServletResponse();
        filter.doFilterInternal(new MockHttpServletRequest("GET", "/members/me"), response, chain);
        assertEquals(503, response.getStatus());
        verifyNoInteractions(households, chain);
    }
}
