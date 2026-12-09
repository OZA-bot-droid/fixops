package com.fixops.gateway.security;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class InternalApiRoutePolicyTest {
    @Test void deniesAllMethodsOnInternalPaths() {
        var matcher=InternalApiRoutePolicy.matcher();
        for(var method:List.of(HttpMethod.GET,HttpMethod.POST,HttpMethod.PUT,HttpMethod.PATCH,HttpMethod.DELETE,HttpMethod.OPTIONS,HttpMethod.HEAD)) {
            for(String path:List.of("/internal","/internal/","/internal/work-orders/1/inventory-check",
                    "/api/internal","/api/internal/","/api/internal/work-orders/1/inventory-check",
                    "/internal/authorization/inventory-operation/check", "/api/internal/authorization/workorder-operation/check", "/internal/authorization/workorder-operation/check")) {
                var result=matcher.matches(MockServerWebExchange.from(MockServerHttpRequest.method(method,path).build())).block();
                assertNotNull(result);
                assertTrue(result.isMatch(),method+" "+path);
            }
        }
    }

    @Test void doesNotBlockPublicRoutes() {
        var matcher=InternalApiRoutePolicy.matcher();
        for(String path:List.of("/api/work-orders/1","/api/inventory/usages","/api/members/login",
                "/api/schedules","/api/work-orders/statistics","/api/organizations/20/admin-lifecycle","/api/organizations/20","/actuator/health","/api/internal-tools")) {
            var result=matcher.matches(MockServerWebExchange.from(MockServerHttpRequest.get(path).build())).block();
            assertNotNull(result);
            assertFalse(result.isMatch(),path);
        }
    }
}
