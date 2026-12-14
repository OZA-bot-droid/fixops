package com.fixops.workorder.booking.controller;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class InternalNotificationBookingEventControllerTest {
    private final JdbcTemplate db=mock(JdbcTemplate.class);
    private final String key="x".repeat(48);
    private final InternalNotificationBookingEventController api=new InternalNotificationBookingEventController(db,key);
    private InternalNotificationBookingEventController.Check input(Long occupancy,Long home){
        return new InternalNotificationBookingEventController.Check(1L,2L,3L,4L,5L,6L,occupancy,home,
            "12345678-1234-1234-1234-123456789abc","2026-12-11T00:00:00Z");
    }
    @Test void rejectsWrongKeyBeforeDatabase(){
        assertEquals(401,assertThrows(ResponseStatusException.class,()->api.check("Bearer wrong",input(null,null))).getStatusCode().value());
        verifyNoInteractions(db);
    }
    @Test void rejectsUnprovedHouseholdSnapshot(){
        assertEquals(400,assertThrows(ResponseStatusException.class,()->api.check("Bearer "+key,input(1L,9L))).getStatusCode().value());
        verifyNoInteractions(db);
        assertEquals(404,assertThrows(ResponseStatusException.class,()->api.check("Bearer "+key,input(1L,4L))).getStatusCode().value());
    }
    @Test void missingProofFailsClosed(){
        assertEquals(404,assertThrows(ResponseStatusException.class,()->api.check("Bearer "+key,input(null,null))).getStatusCode().value());
    }
}
