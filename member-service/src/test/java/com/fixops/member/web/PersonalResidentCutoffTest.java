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

class PersonalResidentCutoffTest {
    private final JdbcTemplate db=mock(JdbcTemplate.class);
    private final String key="x".repeat(48);
    private final InternalAuthorizationController controller=new InternalAuthorizationController(db,"",key,"","");
    private final JwtAuthenticationToken actor=new JwtAuthenticationToken(Jwt.withTokenValue("test").header("alg","RS256").subject("5").claim("account_type","PERSONAL").build());
    private void membership(String kind,String role) {
        when(db.queryForList(contains("select om.id,om.role,o.kind"),eq(5L),eq(20L)))
            .thenReturn(List.of(Map.of("id",6L,"kind",kind,"role",role)));
    }
    @Test void personalBuildingUserNeverGetsResidentAccess() {
        membership("BUILDING","USER");
        var e=assertThrows(ResponseStatusException.class,()->controller.check("workorder",key,new InternalAuthorizationController.Scope(20L,30L,40L),actor));
        assertEquals(403,e.getStatusCode().value());
        verify(db,never()).queryForObject(anyString(),eq(Boolean.class),any(),any(),any(),any());
    }
    @Test void factoryPersonalUserRemainsEligible() {
        membership("FACTORY","USER");
        var response=controller.check("workorder",key,new InternalAuthorizationController.Scope(20L,null,40L),actor);
        assertEquals(true,response.get("success"));
        assertEquals("USER",((Map<?,?>)response.get("data")).get("role"));
    }
    @Test void buildingStaffStillRequiresExactComplexAccess() {
        membership("BUILDING","TECHNICIAN");
        var scope=new InternalAuthorizationController.Scope(20L,30L,40L);
        when(db.queryForObject(contains("a.access_scope=?"),eq(Boolean.class),eq(6L),eq(30L),eq(20L),eq("TECHNICIAN"))).thenReturn(false,true);
        assertThrows(ResponseStatusException.class,()->controller.check("workorder",key,scope,actor));
        assertEquals(true,controller.check("workorder",key,scope,actor).get("success"));
    }
}
