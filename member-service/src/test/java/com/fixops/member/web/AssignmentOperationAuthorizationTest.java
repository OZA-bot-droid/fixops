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
class AssignmentOperationAuthorizationTest {
    final JdbcTemplate db=mock(JdbcTemplate.class);
    final String key="x".repeat(48);
    final InternalAuthorizationController controller=new InternalAuthorizationController(db,key,key,"","");
    final JwtAuthenticationToken actor=new JwtAuthenticationToken(Jwt.withTokenValue("test").header("alg","RS256").subject("5").build());
    final InternalAuthorizationController.AssignmentScope scope=new InternalAuthorizationController.AssignmentScope(20L,30L,70L);
    void grant(boolean owner){
        when(db.queryForList(contains("with requested as"),eq("WORKORDER_ASSIGN"),eq(30L),eq(20L),eq(5L)))
            .thenReturn(List.of(Map.of("membership_id",6L,"kind","BUILDING","is_owner",owner)));
    }
    @Test void delegatedActorAndTargetAllowed(){
        grant(false);
        when(db.queryForObject(contains("om.role='TECHNICIAN'"),eq(Boolean.class),eq(70L),eq(20L),eq(30L),eq(30L))).thenReturn(true);
        var data=(Map<?,?>)controller.checkAssignmentOperation("workorder",key,scope,actor).getBody().get("data");
        assertEquals("DELEGATED",data.get("adminKind"));assertEquals(5L,data.get("memberId"));assertEquals(70L,data.get("technicianId"));
    }
    @Test void missingGrantStopsBeforeTargetLookup(){
        when(db.queryForList(contains("with requested as"),eq("WORKORDER_ASSIGN"),eq(30L),eq(20L),eq(5L))).thenReturn(List.of());
        assertThrows(ResponseStatusException.class,()->controller.checkAssignmentOperation("workorder",key,scope,actor));
        verify(db,never()).queryForObject(contains("om.role='TECHNICIAN'"),eq(Boolean.class),any(),any(),any(),any());
    }
    @Test void ineligibleTargetDeniedEvenForOwner(){
        grant(true);
        when(db.queryForObject(contains("om.role='TECHNICIAN'"),eq(Boolean.class),eq(70L),eq(20L),eq(30L),eq(30L))).thenReturn(false);
        assertThrows(ResponseStatusException.class,()->controller.checkAssignmentOperation("workorder",key,scope,actor));
    }
    @Test void wrongServiceOrKeyDenied(){
        assertThrows(ResponseStatusException.class,()->controller.checkAssignmentOperation("asset",key,scope,actor));
        assertThrows(ResponseStatusException.class,()->controller.checkAssignmentOperation("workorder","wrong",scope,actor));
        verifyNoInteractions(db);
    }
}
