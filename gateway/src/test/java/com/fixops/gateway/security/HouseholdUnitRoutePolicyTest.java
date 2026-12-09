package com.fixops.gateway.security;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import static org.junit.jupiter.api.Assertions.*;

class HouseholdUnitRoutePolicyTest {
    @Test void allowsOnlyExactHouseholdUnitRead() {
        String own = "/api/organizations/20/complexes/30/resident-units/mine";
        assertTrue(HouseholdRoutePolicy.allows(HttpMethod.GET, own));
        assertFalse(HouseholdRoutePolicy.allows(HttpMethod.POST, own));
        assertFalse(HouseholdRoutePolicy.allows(HttpMethod.PATCH, own));
        assertFalse(HouseholdRoutePolicy.allows(HttpMethod.GET, own + "/extra"));
        assertFalse(HouseholdRoutePolicy.allows(HttpMethod.GET, "/api/organizations/0/complexes/30/resident-units/mine"));
        assertFalse(HouseholdRoutePolicy.allows(HttpMethod.GET, "/api/organizations/20/complexes/30/members"));
        assertFalse(HouseholdRoutePolicy.allows(HttpMethod.GET, "/api/resident-enrollments/verification-methods"));
        assertFalse(HouseholdRoutePolicy.allows(HttpMethod.GET, "/api/ai/conversations"));
    }
    @Test void householdBookingAdmissionIsExactAndExcludesStaffOperations() {
        for (String path : java.util.List.of("/api/schedules/requested-by-me","/api/schedules/12",
                "/api/schedules/12/proposals","/api/schedules/calendar/closed-days","/api/schedules/available",
                "/api/work-orders/report/my/12/booking-context","/api/work-orders/report/my/12/booking-history"))
            assertTrue(HouseholdRoutePolicy.allows(HttpMethod.GET,path));
        for (String path : java.util.List.of("/api/schedules","/api/schedules/12/cancel",
                "/api/schedules/12/proposals","/api/schedules/12/proposals/3/accept","/api/schedules/12/proposals/3/reject")) {
            assertTrue(HouseholdRoutePolicy.allows(HttpMethod.POST,path));
            assertFalse(HouseholdRoutePolicy.allows(HttpMethod.DELETE,path));
        }
        for (String path : java.util.List.of("/api/schedules","/api/schedules/my","/api/schedules/0","/api/schedules/12/complete","/api/schedules/12/cancel"))
            assertFalse(HouseholdRoutePolicy.allows(HttpMethod.GET,path));
        for (String path : java.util.List.of("/api/schedules/12/complete","/api/schedules/0/cancel",
                "/api/schedules/12/proposals/0/accept","/api/schedules/12/proposals/3/accept/extra","/api/schedules/available","/api/schedules/my"))
            assertFalse(HouseholdRoutePolicy.allows(HttpMethod.POST,path));
    }
}
