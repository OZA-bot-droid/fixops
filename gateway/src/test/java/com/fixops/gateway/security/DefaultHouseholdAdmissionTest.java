package com.fixops.gateway.security;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.server.authorization.AuthorizationContext;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DefaultHouseholdAdmissionTest {
    private final SessionValidator validator = mock(SessionValidator.class);
    private final SessionAuthorizationManager manager = new SessionAuthorizationManager(validator);
    private final Jwt jwt = Jwt.withTokenValue("test-only").header("alg", "RS256")
            .subject("5").claim("sid", UUID.randomUUID().toString())
            .claim("account_type", "HOUSEHOLD").claim("platform_admin", false)
            .claim("occupancy_version", 2L).build();
    private final JwtAuthenticationToken auth = new JwtAuthenticationToken(jwt, List.of(), "5");

    private boolean granted(MockServerWebExchange exchange) {
        return manager.authorize(Mono.just(auth), new AuthorizationContext(exchange)).block().isGranted();
    }

    @Test void activeHouseholdNeedsNoFeatureFlag() {
        when(validator.isHouseholdActive(jwt)).thenReturn(Mono.just(true));
        assertTrue(granted(MockServerWebExchange.from(MockServerHttpRequest.get("/api/members/me"))));
        verify(validator).isHouseholdActive(jwt);
        verify(validator, never()).isActive(jwt);
    }

    @Test void activeHouseholdBlockedRoutesReturnAccessDeniedAfterSessionLookup() {
        when(validator.isHouseholdActive(jwt)).thenReturn(Mono.just(true));
        var paths = List.of("/api/ai/chat", "/api/inventory/items", "/api/organizations", "/internal/authorization/check");
        for (String path : paths) {
            var exchange = MockServerWebExchange.from(MockServerHttpRequest.get(path));
            assertFalse(granted(exchange));
            assertEquals("ORG_ACCESS_DENIED", exchange.getAttribute(SessionAuthorizationManager.SESSION_ERROR));
        }
        verify(validator, times(paths.size())).isHouseholdActive(jwt);
        verify(validator, never()).isActive(jwt);
    }

    @Test void inactiveHouseholdOnBlockedRouteStillFailsSessionValidation() {
        when(validator.isHouseholdActive(jwt)).thenReturn(Mono.just(false));
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/inventory/items"));
        assertFalse(granted(exchange));
        assertEquals("SESSION_NOT_ACTIVE", exchange.getAttribute(SessionAuthorizationManager.SESSION_ERROR));
        verify(validator).isHouseholdActive(jwt);
        verify(validator, never()).isActive(jwt);
    }

    @Test void inactiveHouseholdFailsClosed() {
        when(validator.isHouseholdActive(jwt)).thenReturn(Mono.just(false));
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/members/me"));
        assertFalse(granted(exchange));
        assertEquals("SESSION_NOT_ACTIVE", exchange.getAttribute(SessionAuthorizationManager.SESSION_ERROR));
    }

    @Test void redisOutageFailsClosed() {
        when(validator.isHouseholdActive(jwt)).thenReturn(Mono.error(new RedisConnectionFailureException("test outage")));
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/members/me"));
        assertFalse(granted(exchange));
        assertEquals("SESSION_STORE_UNAVAILABLE", exchange.getAttribute(SessionAuthorizationManager.SESSION_ERROR));
    }
}
