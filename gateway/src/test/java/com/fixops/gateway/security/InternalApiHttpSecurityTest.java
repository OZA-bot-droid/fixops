package com.fixops.gateway.security;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.web.server.WebFilterChainProxy;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.server.WebHandler;
import org.springframework.data.redis.RedisConnectionFailureException;
import reactor.core.publisher.Mono;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class InternalApiHttpSecurityTest {
    private final AtomicInteger downstream = new AtomicInteger();
    private SessionValidator sessions;
    private WebTestClient client;

    @BeforeEach void setup() {
        sessions = mock(SessionValidator.class);
        when(sessions.isActive(any(Jwt.class))).thenReturn(Mono.just(true));
        ReactiveJwtDecoder decoder = token -> {
            if (!List.of("ADMIN","TECHNICIAN","PLATFORM_ADMIN","USER").contains(token))
                return Mono.error(new BadJwtException("invalid fixture token"));
            return Mono.just(Jwt.withTokenValue(token).header("alg","RS256")
                    .subject("10").issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60))
                    .claim("account_type","PERSONAL").claim("role",token)
                    .claim("platform_admin","PLATFORM_ADMIN".equals(token)).claim("sid","fixture").build());
        };
        var http = ServerHttpSecurity.http();
        http.oauth2ResourceServer(o -> o.jwt(j -> j.jwtDecoder(decoder)));
        var chain = new GatewaySecurity().security(http,new SessionAuthorizationManager(sessions));
        WebHandler handler = exchange -> {
            downstream.incrementAndGet();
            exchange.getResponse().setStatusCode(org.springframework.http.HttpStatus.OK);
            return exchange.getResponse().setComplete();
        };
        client = WebTestClient.bindToWebHandler(handler).webFilter(new WebFilterChainProxy(chain)).build();
    }

    private static final List<String> PATHS=List.of("/internal","/internal/",
            "/internal/work-orders/81/inventory-check","/internal/authorization/inventory-operation/check",
            "/api/internal","/api/internal/","/api/internal/work-orders/81/inventory-check",
            "/api/internal/authorization/inventory-operation/check",
            "/internal/work-orders/read-check","/api/internal/work-orders/read-check",
            "/internal/work-orders/booking-availability-check","/api/internal/work-orders/booking-availability-check");

    @Test void anonymousInternalRequestsNeverReachHandler() {
        for(String path:PATHS)
            client.post().uri(path).header("X-Request-Id","contract-anonymous")
                    .exchange().expectStatus().isUnauthorized()
                    .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_JSON)
                    .expectHeader().valueEquals("Cache-Control","no-store")
                    .expectHeader().valueEquals("WWW-Authenticate","Bearer")
                    .expectBody().jsonPath("$.success").isEqualTo(false)
                    .jsonPath("$.error.code").isEqualTo("UNAUTHENTICATED")
                    .jsonPath("$.traceId").isEqualTo("contract-anonymous")
                    .jsonPath("$.timestamp").exists();
        assertEquals(0,downstream.get());
        verifyNoInteractions(sessions);
    }

    @Test void allAuthenticatedRolesDeniedOnBothInternalPrefixes() {
        for(String role:List.of("ADMIN","TECHNICIAN","PLATFORM_ADMIN","USER"))
            for(String path:PATHS)
                client.post().uri(path).headers(h->h.setBearerAuth(role))
                        .exchange().expectStatus().isForbidden()
                        .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_JSON)
                        .expectHeader().valueEquals("Cache-Control","no-store")
                        .expectBody().jsonPath("$.success").isEqualTo(false)
                        .jsonPath("$.error.code").isEqualTo("ORG_ACCESS_DENIED");
        assertEquals(0,downstream.get());
        verifyNoInteractions(sessions);
    }

    @Test void serviceHeadersCannotBypassGatewayAndMethodsAreDenied() {
        for(HttpMethod method:List.of(HttpMethod.GET,HttpMethod.POST,HttpMethod.PUT,HttpMethod.PATCH,HttpMethod.DELETE,HttpMethod.OPTIONS,HttpMethod.HEAD))
            client.method(method).uri("/api/internal/work-orders/81/inventory-check")
                    .headers(h->h.setBearerAuth("ADMIN"))
                    .header("X-FixOps-Service","inventory")
                    .header("X-FixOps-Service-Key","fixture-only-"+"x".repeat(48))
                    .exchange().expectStatus().isForbidden();
        client.post().uri("/internal/authorization/inventory-operation/check")
                .header("X-FixOps-Service","workorder").header("X-FixOps-Service-Key","x".repeat(48))
                .exchange().expectStatus().isUnauthorized();
        assertEquals(0,downstream.get());
        verifyNoInteractions(sessions);
    }

    @Test void publicRoutesRetainAuthenticationAndSessionPolicy() {
        client.post().uri("/api/members/login").exchange().expectStatus().isOk();
        client.get().uri("/actuator/health").exchange().expectStatus().isOk();
        client.get().uri("/api/inventory/usages").exchange().expectStatus().isUnauthorized();
        client.get().uri("/api/work-orders/81").headers(h->h.setBearerAuth("ADMIN"))
                .exchange().expectStatus().isOk();
        assertEquals(3,downstream.get());
        when(sessions.isActive(any(Jwt.class))).thenReturn(Mono.just(false));
        client.get().uri("/api/inventory/usages").headers(h->h.setBearerAuth("TECHNICIAN"))
                .exchange().expectStatus().isUnauthorized().expectBody()
                .jsonPath("$.error.code").isEqualTo("SESSION_NOT_ACTIVE");
        when(sessions.isActive(any(Jwt.class))).thenReturn(Mono.error(new RedisConnectionFailureException("fixture outage")));
        client.get().uri("/api/inventory/usages").headers(h->h.setBearerAuth("ADMIN"))
                .exchange().expectStatus().isEqualTo(503).expectBody()
                .jsonPath("$.error.code").isEqualTo("SESSION_STORE_UNAVAILABLE");
        assertEquals(3,downstream.get());
    }
    @Test void malformedBearerCannotReachInternalHandler() {
        client.post().uri("/internal/work-orders/81/inventory-check").headers(h->h.setBearerAuth("invalid"))
                .exchange().expectStatus().isUnauthorized();
        assertEquals(0,downstream.get());
        verifyNoInteractions(sessions);
    }
}
