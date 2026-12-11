package com.fixops.workorder.booking.controller;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class InternalNotificationBookingControllerTest {
    final JdbcTemplate db=mock(JdbcTemplate.class);
    final String key="k".repeat(48);
    final InternalNotificationBookingController controller=new InternalNotificationBookingController(db,key);
    final InternalNotificationBookingController.Check valid=new InternalNotificationBookingController.Check(1L,2L,3L,4L,5L,6L,null,null);
    @Test void missingOrWrongServiceKeyNeverQueries(){
        assertEquals(HttpStatus.UNAUTHORIZED,assertThrows(ResponseStatusException.class,()->controller.check(null,valid)).getStatusCode());
        assertEquals(HttpStatus.UNAUTHORIZED,assertThrows(ResponseStatusException.class,()->controller.check("Bearer wrong",valid)).getStatusCode());
        verifyNoInteractions(db);
    }
    @Test void invalidScopeAndHouseholdAreRejectedBeforeQuery(){
        var invalid=new InternalNotificationBookingController.Check(0L,2L,3L,4L,5L,6L,null,null);
        var household=new InternalNotificationBookingController.Check(1L,2L,3L,4L,5L,6L,7L,8L);
        assertEquals(HttpStatus.BAD_REQUEST,assertThrows(ResponseStatusException.class,()->controller.check("Bearer "+key,invalid)).getStatusCode());
        assertEquals(HttpStatus.NOT_FOUND,assertThrows(ResponseStatusException.class,()->controller.check("Bearer "+key,household)).getStatusCode());
        verifyNoInteractions(db);
    }
    @Test void exactScopeIsReturnedOnlyForMatchingConfirmedReservation(){
        when(db.queryForObject(anyString(),eq(Boolean.class),eq(1L),eq(5L),eq(2L),eq(3L),eq(4L),eq(6L))).thenReturn(true);
        var response=controller.check("Bearer "+key,valid);
        assertEquals(valid,response.getBody());assertEquals("no-store",response.getHeaders().getCacheControl());
        verify(db).queryForObject(contains("s.status='CONFIRMED'"),eq(Boolean.class),eq(1L),eq(5L),eq(2L),eq(3L),eq(4L),eq(6L));
    }
    @Test void missingOrWrongScopeNeverReturnsProof(){
        when(db.queryForObject(anyString(),eq(Boolean.class),eq(1L),eq(5L),eq(2L),eq(3L),eq(4L),eq(6L))).thenReturn(false);
        assertEquals(HttpStatus.NOT_FOUND,assertThrows(ResponseStatusException.class,()->controller.check("Bearer "+key,valid)).getStatusCode());
    }
}
