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

class AssignmentTargetAuthorizationTest {
    final JdbcTemplate db=mock(JdbcTemplate.class);
    final String key="x".repeat(48);
    final InternalAuthorizationController controller=new InternalAuthorizationController(db,"",key,"","");
    final JwtAuthenticationToken actor=new JwtAuthenticationToken(Jwt.withTokenValue("test").header("alg","RS256").subject("5").build());
    final InternalAuthorizationController.AssignmentScope scope=new InternalAuthorizationController.AssignmentScope(20L,null,70L);
    void actorRole(String role){
        when(db.queryForList(contains("select om.id,om.role,o.kind"),eq(5L),eq(20L)))
            .thenReturn(List.of(Map.of("id",6L,"role",role,"kind","FACTORY")));
    }
    void owner(){
        when(db.queryForObject(contains("organization_admin_owners own"),eq(Boolean.class),eq(20L),eq(5L))).thenReturn(true);
    }
    @Test void acceptsEligibleTarget(){
        owner();
        actorRole("ADMIN");
        when(db.queryForObject(contains("om.role='TECHNICIAN'"),eq(Boolean.class),eq(70L),eq(20L),isNull(),isNull())).thenReturn(true);
        assertEquals(true,controller.assignmentTarget("workorder",key,scope,actor).get("success"));
    }
    @Test void rejectsIneligibleTarget(){
        owner();
        actorRole("ADMIN");
        assertThrows(ResponseStatusException.class,()->controller.assignmentTarget("workorder",key,scope,actor));
    }
    @Test void rejectsNonOwnerAdminBeforeTargetLookup(){
        actorRole("ADMIN");
        assertEquals(403,assertThrows(ResponseStatusException.class,()->controller.assignmentTarget("workorder",key,scope,actor)).getStatusCode().value());
        verify(db,never()).queryForObject(contains("om.role='TECHNICIAN'"),eq(Boolean.class),any(),any(),any(),any());
    }
    @Test void rejectsNonAdminBeforeTargetLookup(){
        actorRole("TECHNICIAN");
        assertThrows(ResponseStatusException.class,()->controller.assignmentTarget("workorder",key,scope,actor));
        verify(db,never()).queryForObject(contains("om.role='TECHNICIAN'"),eq(Boolean.class),any(),any(),any(),any());
    }
    @Test void rejectsWrongServiceBeforeDatabase(){
        assertThrows(ResponseStatusException.class,()->controller.assignmentTarget("asset",key,scope,actor));
        verifyNoInteractions(db);
    }
    @Test void rejectsWrongKeyBeforeDatabase(){
        assertThrows(ResponseStatusException.class,()->controller.assignmentTarget("workorder","wrong",scope,actor));
        verifyNoInteractions(db);
    }
    @Test void buildingRequiresBothActorAndTargetComplexAccess(){
        owner();
        when(db.queryForList(contains("select om.id,om.role,o.kind"),eq(5L),eq(20L)))
            .thenReturn(List.of(Map.of("id",6L,"role","ADMIN","kind","BUILDING")));
        var building=new InternalAuthorizationController.AssignmentScope(20L,30L,70L);
        when(db.queryForObject(contains("a.access_scope=?"),eq(Boolean.class),eq(6L),eq(30L),eq(20L),eq("ADMIN"))).thenReturn(true);
        when(db.queryForObject(contains("om.role='TECHNICIAN'"),eq(Boolean.class),eq(70L),eq(20L),eq(30L),eq(30L))).thenReturn(false,true);
        assertThrows(ResponseStatusException.class,()->controller.assignmentTarget("workorder",key,building,actor));
        assertEquals(true,controller.assignmentTarget("workorder",key,building,actor).get("success"));
    }
}
