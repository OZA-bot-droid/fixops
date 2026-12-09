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

class ReportOperationAuthorizationTest {
    final JdbcTemplate db=mock(JdbcTemplate.class);
    final String key="x".repeat(48);
    final InternalAuthorizationController controller=new InternalAuthorizationController(db,key,key,"","");
    final JwtAuthenticationToken actor=new JwtAuthenticationToken(Jwt.withTokenValue("test").header("alg","RS256").subject("5").build());
    InternalAuthorizationController.ReportOperationScope scope(String op){return new InternalAuthorizationController.ReportOperationScope(20L,30L,op);}
    @Test void delegatedReadUsesLiveGrant(){
        when(db.queryForList(contains("om.role='TECHNICIAN'"),eq(20L),eq(5L),eq(30L),eq(30L))).thenReturn(List.of());
        when(db.queryForList(contains("with requested as"),eq("REPORT_READ"),eq(30L),eq(20L),eq(5L))).thenReturn(List.of(Map.of("membership_id",6L,"kind","BUILDING","is_owner",false)));
        var response=controller.checkReportOperation("workorder",key,scope("REPORT_READ"),actor);
        assertEquals(true,response.getBody().get("success"));
        assertEquals("DELEGATED",((Map<?,?>)response.getBody().get("data")).get("adminKind"));
    }
    @Test void technicianReadPreserved(){
        when(db.queryForList(contains("om.role='TECHNICIAN'"),eq(20L),eq(5L),eq(30L),eq(30L))).thenReturn(List.of(Map.of("id",6L,"kind","BUILDING")));
        var response=controller.checkReportOperation("workorder",key,scope("REPORT_READ"),actor);
        assertEquals("TECHNICIAN",((Map<?,?>)response.getBody().get("data")).get("role"));
    }
    @Test void manageWithoutGrantDenied(){
        when(db.queryForList(contains("with requested as"),eq("REPORT_MANAGE"),eq(30L),eq(20L),eq(5L))).thenReturn(List.of());
        assertThrows(ResponseStatusException.class,()->controller.checkReportOperation("workorder",key,scope("REPORT_MANAGE"),actor));
        verify(db,never()).queryForList(contains("om.role='TECHNICIAN'"),eq(20L),eq(5L),eq(30L),eq(30L));
    }
    @Test void wrongServiceOrOperationDeniedBeforeDb(){
        assertThrows(ResponseStatusException.class,()->controller.checkReportOperation("asset",key,scope("REPORT_READ"),actor));
        assertThrows(ResponseStatusException.class,()->controller.checkReportOperation("workorder",key,scope("WORKORDER_WRITE"),actor));
        verifyNoInteractions(db);
    }
}
