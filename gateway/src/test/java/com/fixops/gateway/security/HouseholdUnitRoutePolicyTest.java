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
}
