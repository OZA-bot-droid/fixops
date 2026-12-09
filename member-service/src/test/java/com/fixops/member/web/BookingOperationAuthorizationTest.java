package com.fixops.member.web;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.server.ResponseStatusException;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
class BookingOperationAuthorizationTest {
    final JdbcTemplate db=mock(JdbcTemplate.class);
    final String key="x".repeat(48);
    final InternalAuthorizationController controller=new InternalAuthorizationController(db,key,key,key,key);
    final JwtAuthenticationToken actor=new JwtAuthenticationToken(Jwt.withTokenValue("test").header("alg","RS256").subject("5").build());
    InternalAuthorizationController.BookingOperationScope scope(String op){return new InternalAuthorizationController.BookingOperationScope(20L,30L,40L,op);}
    @Test void adminReadRequiresReadPermission(){
        when(db.queryForList(contains("with requested as"),eq("BOOKING_READ"),eq(30L),eq(20L),eq(5L)))
            .thenReturn(List.of(Map.of("membership_id",6L,"kind","BUILDING","is_owner",false)));
        var result=controller.checkBookingOperation("workorder",key,scope("BOOKING_ADMIN_READ"),actor);
        assertEquals("DELEGATED",((Map<?,?>)result.getBody().get("data")).get("adminKind"));
        verify(db).queryForList(contains("with requested as"),eq("BOOKING_READ"),eq(30L),eq(20L),eq(5L));
        verifyNoMoreInteractions(db);
    }
    @Test void approveCannotUseWriteGrant(){
        assertThrows(ResponseStatusException.class,()->controller.checkBookingOperation("workorder",key,scope("BOOKING_APPROVE"),actor));
        verify(db).queryForList(contains("with requested as"),eq("BOOKING_APPROVE"),eq(30L),eq(20L),eq(5L));
    }
    @Test void techPositiveRoleDecision(){
        when(db.queryForList(contains("om.role='TECHNICIAN'"),eq(20L),eq(5L),eq(true),eq(true),eq(30L),eq(30L)))
            .thenReturn(List.of(Map.of("id",6L,"kind","BUILDING","role","TECHNICIAN")));
        assertEquals("TECHNICIAN",((Map<?,?>)controller.checkBookingOperation("workorder",key,scope("BOOKING_WRITE"),actor).getBody().get("data")).get("role"));
        verify(db,never()).queryForList(contains("with requested as"),any(),any(),any(),any());
    }
    @Test void wrongServiceAndUnknownOperationDeniedBeforeQuery(){
        assertThrows(ResponseStatusException.class,()->controller.checkBookingOperation("asset",key,scope("BOOKING_READ"),actor));
        assertThrows(ResponseStatusException.class,()->controller.checkBookingOperation("workorder",key,scope("WORKORDER_WRITE"),actor));
        verifyNoInteractions(db);
    }
}
