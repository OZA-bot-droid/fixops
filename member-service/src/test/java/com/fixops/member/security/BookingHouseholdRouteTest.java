package com.fixops.member.security;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class BookingHouseholdRouteTest {
    @Test void onlyExactPostRouteAdded(){
        assertTrue(HouseholdRoutePolicy.allows("POST","/internal/authorization/booking-operation/check"));
        assertFalse(HouseholdRoutePolicy.allows("GET","/internal/authorization/booking-operation/check"));
        assertFalse(HouseholdRoutePolicy.allows("POST","/internal/authorization/booking-operation/check/extra"));
        assertFalse(HouseholdRoutePolicy.allows("POST","/internal/authorization/permissions/check"));
    }
}
