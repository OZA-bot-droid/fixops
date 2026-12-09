package com.fixops.member.security;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HouseholdUnitRoutePolicyTest {
    @Test void allowsOnlyExactHouseholdUnitRead() {
        String own = "/organizations/20/complexes/30/resident-units/mine";
        assertTrue(HouseholdRoutePolicy.allows("GET", own));
        assertFalse(HouseholdRoutePolicy.allows("POST", own));
        assertFalse(HouseholdRoutePolicy.allows("PATCH", own));
        assertFalse(HouseholdRoutePolicy.allows("GET", own + "/extra"));
        assertFalse(HouseholdRoutePolicy.allows("GET", "/organizations/20/complexes/0/resident-units/mine"));
        assertFalse(HouseholdRoutePolicy.allows("GET", "/organizations/20/complexes/30/members"));
        assertFalse(HouseholdRoutePolicy.allows("GET", "/resident-enrollments/verification-methods"));
    }
}
