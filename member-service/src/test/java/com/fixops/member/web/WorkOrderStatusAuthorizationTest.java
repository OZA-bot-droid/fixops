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
class WorkOrderStatusAuthorizationTest {
    final JdbcTemplate db=mock(JdbcTemplate.class);
    final String key="x".repeat(48);
    final InternalAuthorizationController controller=new InternalAuthorizationController(db,key,key,"","");
    final JwtAuthenticationToken actor=new JwtAuthenticationToken(Jwt.withTokenValue("test").header("alg","RS256").subject("5").build());
    InternalAuthorizationController.WorkOrderOperationScope scope(String op){return new InternalAuthorizationController.WorkOrderOperationScope(20L,30L,op);}
    @Test void adminCompletionRequiresApproveNotWrite(){
        when(db.queryForList(contains("om.role='TECHNICIAN'"),eq(20L),eq(5L),eq(30L),eq(30L))).thenReturn(List.of());
        when(db.queryForList(contains("with requested as"),eq("WORKORDER_APPROVE"),eq(30L),eq(20L),eq(5L))).thenReturn(List.of());
        assertThrows(ResponseStatusException.class,()->controller.checkWorkOrderOperation("workorder",key,scope("WORKORDER_COMPLETE"),actor));
        verify(db).queryForList(contains("with requested as"),eq("WORKORDER_APPROVE"),eq(30L),eq(20L),eq(5L));
        verifyNoMoreInteractionsAfterTechnicianCheck();
    }
    private void verifyNoMoreInteractionsAfterTechnicianCheck(){
        verify(db).queryForList(contains("om.role='TECHNICIAN'"),eq(20L),eq(5L),eq(30L),eq(30L));
        verifyNoMoreInteractions(db);
    }
    @Test void adminStatusRequiresWriteAndNoTechnicianRoute(){
        when(db.queryForList(contains("with requested as"),eq("WORKORDER_WRITE"),eq(30L),eq(20L),eq(5L))).thenReturn(List.of(Map.of("membership_id",6L,"kind","BUILDING","is_owner",false)));
        assertEquals(true,controller.checkWorkOrderOperation("workorder",key,scope("WORKORDER_ADMIN_STATUS"),actor).getBody().get("success"));
        verify(db,never()).queryForList(contains("om.role='TECHNICIAN'"),any(),any(),any(),any());
    }
    @Test void technicianStartAndCompleteRemainAllowed(){
        when(db.queryForList(contains("om.role='TECHNICIAN'"),eq(20L),eq(5L),eq(30L),eq(30L))).thenReturn(List.of(Map.of("id",6L,"kind","BUILDING")));
        for(String op:List.of("WORKORDER_START","WORKORDER_COMPLETE")){
            var response=controller.checkWorkOrderOperation("workorder",key,scope(op),actor);
            assertEquals("TECHNICIAN",((Map<?,?>)response.getBody().get("data")).get("role"));
        }
        verify(db,never()).queryForList(contains("with requested as"),any(),any(),any(),any());
    }
}
