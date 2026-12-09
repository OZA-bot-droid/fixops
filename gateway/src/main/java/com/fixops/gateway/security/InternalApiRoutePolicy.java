package com.fixops.gateway.security;

import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatcher;
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatchers;

/** Internal service endpoints must never be exposed through the public gateway. */
final class InternalApiRoutePolicy {
    private InternalApiRoutePolicy() {}
    static ServerWebExchangeMatcher matcher() {
        return ServerWebExchangeMatchers.pathMatchers(
                "/internal", "/internal/**", "/api/internal", "/api/internal/**");
    }
}
