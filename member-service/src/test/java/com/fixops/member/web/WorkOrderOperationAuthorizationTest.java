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

class WorkOrderOperationAuthorizationTest {
    final JdbcTemplate db=mock(JdbcTemplate.class);
    final String key="x".repeat(48);
    final InternalAuthorizationController controller=new InternalAuthorizationController(db,key,key,"","");
    final JwtAuthenticationToken actor=new JwtAuthenticationToken(Jwt.withTokenValue("test").header("alg","RS256").subject("5").build());
    InternalAuthorizationController.WorkOrderOperationScope scope(String op){return new InternalAuthorizationController.WorkOrderOperationScope(20L,30L,op);}
    @Test void reportConversionRequiresBothGrantsInOneBatch(){
        when(db.queryForList(contains("om.role='TECHNICIAN'"),eq(20L),eq(5L),eq(30L),eq(30L))).thenReturn(List.of());
        when(db.queryForList(contains("with requested as"),eq("WORKORDER_WRITE,REPORT_MANAGE"),eq(30L),eq(20L),eq(5L)))
            .thenReturn(List.of(Map.of("membership_id",6L,"kind","BUILDING","is_owner",false)));
        var response=controller.checkWorkOrderOperation("workorder",key,scope("WORKORDER_CREATE_FROM_REPORT"),actor);
        assertEquals("DELEGATED",((Map<?,?>)response.getBody().get("data")).get("adminKind"));
        verify(db).queryForList(contains("with requested as"),eq("WORKORDER_WRITE,REPORT_MANAGE"),eq(30L),eq(20L),eq(5L));
    }
    @Test void missingCombinedGrantDeniedWithoutRetry(){
        when(db.queryForList(contains("om.role='TECHNICIAN'"),eq(20L),eq(5L),eq(30L),eq(30L))).thenReturn(List.of());
        when(db.queryForList(contains("with requested as"),eq("WORKORDER_WRITE,REPORT_MANAGE"),eq(30L),eq(20L),eq(5L))).thenReturn(List.of());
        assertThrows(ResponseStatusException.class,()->controller.checkWorkOrderOperation("workorder",key,scope("WORKORDER_CREATE_FROM_REPORT"),actor));
        verify(db).queryForList(contains("om.role='TECHNICIAN'"),eq(20L),eq(5L),eq(30L),eq(30L));
        verify(db).queryForList(contains("with requested as"),eq("WORKORDER_WRITE,REPORT_MANAGE"),eq(30L),eq(20L),eq(5L));
        verifyNoMoreInteractions(db);
    }
    @Test void technicianCanStillCreateAndSelfAssign(){
        when(db.queryForList(contains("om.role='TECHNICIAN'"),eq(20L),eq(5L),eq(30L),eq(30L))).thenReturn(List.of(Map.of("id",6L,"kind","BUILDING")));
        for(String op:List.of("WORKORDER_CREATE","WORKORDER_CREATE_FROM_REPORT","WORKORDER_READ")){
            var response=controller.checkWorkOrderOperation("workorder",key,scope(op),actor);
            assertEquals("TECHNICIAN",((Map<?,?>)response.getBody().get("data")).get("role"));
        }
        verify(db,never()).queryForList(contains("with requested as"),any(),any(),any(),any());
    }
    @Test void adminListCannotUseTechnicianRoute(){
        when(db.queryForList(contains("with requested as"),eq("WORKORDER_READ"),eq(30L),eq(20L),eq(5L))).thenReturn(List.of());
        assertThrows(ResponseStatusException.class,()->controller.checkWorkOrderOperation("workorder",key,scope("WORKORDER_ADMIN_READ"),actor));
        verify(db,never()).queryForList(contains("om.role='TECHNICIAN'"),any(),any(),any(),any());
    }
    @Test void directCreateDoesNotRequireReportGrant(){
        when(db.queryForList(contains("om.role='TECHNICIAN'"),eq(20L),eq(5L),eq(30L),eq(30L))).thenReturn(List.of());
        when(db.queryForList(contains("with requested as"),eq("WORKORDER_WRITE"),eq(30L),eq(20L),eq(5L))).thenReturn(List.of(Map.of("membership_id",6L,"kind","BUILDING","is_owner",true)));
        assertEquals(true,controller.checkWorkOrderOperation("workorder",key,scope("WORKORDER_CREATE"),actor).getBody().get("success"));
    }
    @Test void wrongServiceOrUnmigratedOperationDeniedBeforeDb(){
        assertThrows(ResponseStatusException.class,()->controller.checkWorkOrderOperation("asset",key,scope("WORKORDER_READ"),actor));
        assertThrows(ResponseStatusException.class,()->controller.checkWorkOrderOperation("workorder",key,scope("WORKORDER_ASSIGN"),actor));
        verifyNoInteractions(db);
    }

    @Test void aiReadOnlyOperationsUseOwnKeyAndExactGrant(){
        String aiKey="a".repeat(48);
        var ai=new InternalAuthorizationController(db,key,key,"",aiKey);
        when(db.queryForList(contains("with requested as"),eq("WORKORDER_READ"),eq(30L),eq(20L),eq(5L)))
            .thenReturn(List.of(Map.of("membership_id",6L,"kind","BUILDING","is_owner",false)));
        when(db.queryForList(contains("om.role='TECHNICIAN'"),eq(20L),eq(5L),eq(30L),eq(30L))).thenReturn(List.of());
        for(String op:List.of("WORKORDER_READ","WORKORDER_ADMIN_READ")){
            var response=ai.checkWorkOrderOperation("ai",aiKey,scope(op),actor);
            var data=(Map<?,?>)response.getBody().get("data");
            assertEquals(op,data.get("operation"));
            assertEquals("ADMIN",data.get("role"));
            assertEquals("DELEGATED",data.get("adminKind"));
            assertEquals(30L,data.get("complexId"));
            assertEquals("no-store",response.getHeaders().getCacheControl());
        }
        verify(db,times(2)).queryForList(contains("with requested as"),eq("WORKORDER_READ"),eq(30L),eq(20L),eq(5L));
    }

    @Test void aiWriteAndWrongKeyRejectedBeforeDb(){
        String aiKey="a".repeat(48);
        var ai=new InternalAuthorizationController(db,key,key,"",aiKey);
        for(String op:List.of("WORKORDER_CREATE","WORKORDER_CREATE_FROM_REPORT","WORKORDER_START","WORKORDER_COMPLETE","WORKORDER_ADMIN_STATUS","WORKORDER_ASSIGN","REPORT_MANAGE","ASSET_READ")){
            assertEquals(403,assertThrows(ResponseStatusException.class,
                ()->ai.checkWorkOrderOperation("ai",aiKey,scope(op),actor)).getStatusCode().value());
        }
        assertThrows(ResponseStatusException.class,()->ai.checkWorkOrderOperation("ai",key,scope("WORKORDER_READ"),actor));
        assertThrows(ResponseStatusException.class,()->ai.checkWorkOrderOperation("workorder",aiKey,scope("WORKORDER_READ"),actor));
        assertThrows(ResponseStatusException.class,()->ai.checkWorkOrderOperation("ai",aiKey,scope(null),actor));
        var household=new JwtAuthenticationToken(Jwt.withTokenValue("fixture").header("alg","RS256").subject("5").claim("account_type","HOUSEHOLD").claim("occupancy_version",1).build());
        assertThrows(ResponseStatusException.class,()->ai.checkWorkOrderOperation("ai",aiKey,scope("WORKORDER_READ"),household));
        verifyNoInteractions(db);
    }

    @Test void aiTechnicianScopeIsNotAdminListPermission(){
        String aiKey="a".repeat(48);
        var ai=new InternalAuthorizationController(db,key,key,"",aiKey);
        when(db.queryForList(contains("om.role='TECHNICIAN'"),eq(20L),eq(5L),eq(30L),eq(30L)))
            .thenReturn(List.of(Map.of("id",6L,"kind","BUILDING")));
        when(db.queryForList(contains("with requested as"),eq("WORKORDER_READ"),eq(30L),eq(20L),eq(5L))).thenReturn(List.of());
        var response=ai.checkWorkOrderOperation("ai",aiKey,scope("WORKORDER_READ"),actor);
        assertEquals("TECHNICIAN",((Map<?,?>)response.getBody().get("data")).get("role"));
        assertThrows(ResponseStatusException.class,()->ai.checkWorkOrderOperation("ai",aiKey,scope("WORKORDER_ADMIN_READ"),actor));
        verify(db,times(1)).queryForList(contains("om.role='TECHNICIAN'"),eq(20L),eq(5L),eq(30L),eq(30L));
    }
    @Test void statisticsRequiresExactGrantAndWorkorderService(){
        when(db.queryForList(contains("with requested as"),eq("STATISTICS_READ"),eq(30L),eq(20L),eq(5L))).thenReturn(List.of(Map.of("membership_id",6L,"kind","BUILDING","is_owner",false)));
        var result=controller.checkWorkOrderOperation("workorder",key,scope("STATISTICS_READ"),actor);
        assertEquals("ADMIN",((Map<?,?>)result.getBody().get("data")).get("role"));
        verify(db).queryForList(contains("with requested as"),eq("STATISTICS_READ"),eq(30L),eq(20L),eq(5L));
        assertThrows(ResponseStatusException.class,()->controller.checkWorkOrderOperation("ai",key,scope("STATISTICS_READ"),actor));
        verifyNoMoreInteractions(db);
    }
    @Test void statisticsMissingGrantDenied(){
        when(db.queryForList(contains("with requested as"),eq("STATISTICS_READ"),eq(30L),eq(20L),eq(5L))).thenReturn(List.of());
        assertThrows(ResponseStatusException.class,()->controller.checkWorkOrderOperation("workorder",key,scope("STATISTICS_READ"),actor));
        verify(db).queryForList(contains("with requested as"),eq("STATISTICS_READ"),eq(30L),eq(20L),eq(5L));
        verifyNoMoreInteractions(db);
    }
    @Test void statisticsAuditRequiresOwnerAndLiveGrant(){
        when(db.queryForList(contains("with requested as"),eq("STATISTICS_READ"),eq(30L),eq(20L),eq(5L)))
            .thenReturn(List.of(Map.of("membership_id",6L,"kind","BUILDING","is_owner",true)),
                List.of(Map.of("membership_id",6L,"kind","BUILDING","is_owner",false)),List.of());
        assertEquals(true,controller.checkWorkOrderOperation("workorder",key,scope("STATISTICS_AUDIT_READ"),actor).getBody().get("success"));
        assertThrows(ResponseStatusException.class,()->controller.checkWorkOrderOperation("workorder",key,scope("STATISTICS_AUDIT_READ"),actor));
        assertThrows(ResponseStatusException.class,()->controller.checkWorkOrderOperation("workorder",key,scope("STATISTICS_AUDIT_READ"),actor));
        assertThrows(ResponseStatusException.class,()->controller.checkWorkOrderOperation("ai",key,scope("STATISTICS_AUDIT_READ"),actor));
        verify(db,times(3)).queryForList(contains("with requested as"),eq("STATISTICS_READ"),eq(30L),eq(20L),eq(5L));
    }
    @Test void nameContextsAreServiceSpecific(){
        var isolated=new InternalAuthorizationController(db,"a".repeat(48),key,"i".repeat(48),"z".repeat(48));
        for(String context:List.of("STATISTICS","STATISTICS_AUDIT","WORKORDER","BOOKING","REPORT_OWNER","REPORT_STAFF")){
            var names=new InternalAuthorizationController.MemberNamesScope(20L,30L,null,context,List.of(5L));
            assertEquals(403,assertThrows(ResponseStatusException.class,()->isolated.getMemberNames("inventory","i".repeat(48),names,actor)).getStatusCode().value());
        }
        var inventory=new InternalAuthorizationController.MemberNamesScope(20L,30L,null,"INVENTORY",List.of(5L));
        assertEquals(403,assertThrows(ResponseStatusException.class,()->isolated.getMemberNames("workorder",key,inventory,actor)).getStatusCode().value());
        var invalidLocation=new InternalAuthorizationController.MemberNamesScope(20L,30L,40L,"STATISTICS",List.of(5L));
        assertEquals(403,assertThrows(ResponseStatusException.class,()->isolated.getMemberNames("workorder",key,invalidLocation,actor)).getStatusCode().value());
        verifyNoInteractions(db);
    }
    @Test void statisticsNamesCannotBypassOwnerGate(){
        when(db.queryForList(contains("with requested as"),eq("STATISTICS_READ"),eq(30L),eq(20L),eq(5L)))
            .thenReturn(List.of(Map.of("membership_id",6L,"kind","BUILDING","is_owner",false)));
        var names=new InternalAuthorizationController.MemberNamesScope(20L,30L,null,"STATISTICS_AUDIT",List.of(5L));
        assertEquals(403,assertThrows(ResponseStatusException.class,()->controller.getMemberNames("workorder",key,names,actor)).getStatusCode().value());
        verify(db).queryForList(contains("with requested as"),eq("STATISTICS_READ"),eq(30L),eq(20L),eq(5L));
        verifyNoMoreInteractions(db);
    }
    @Test void auditServiceCredentialsFailClosedBeforeDatabase(){
        String asset="a".repeat(48),inventory="i".repeat(48),ai="z".repeat(48);
        var isolated=new InternalAuthorizationController(db,asset,key,inventory,ai);
        for(String bad:new String[]{null,""," ","x".repeat(47),"x".repeat(47)+"y",key+" ",asset,inventory,ai}){
            assertEquals(403,assertThrows(ResponseStatusException.class,()->isolated.checkWorkOrderOperation("workorder",bad,scope("STATISTICS_AUDIT_READ"),actor)).getStatusCode().value());
        }
        for(String caller:new String[]{null,"","unknown","asset","inventory","ai"}){
            assertEquals(403,assertThrows(ResponseStatusException.class,()->isolated.checkWorkOrderOperation(caller,key,scope("STATISTICS_AUDIT_READ"),actor)).getStatusCode().value());
        }
        verifyNoInteractions(db);
    }
    @Test void serviceIdentityAndOwnKeyCannotBypassAuditOperation(){
        var isolated=new InternalAuthorizationController(db,"a".repeat(48),key,"i".repeat(48),"z".repeat(48));
        for(var entry:Map.of("asset","a".repeat(48),"inventory","i".repeat(48),"ai","z".repeat(48)).entrySet()){
            assertEquals(403,assertThrows(ResponseStatusException.class,()->isolated.checkWorkOrderOperation(entry.getKey(),entry.getValue(),scope("STATISTICS_AUDIT_READ"),actor)).getStatusCode().value());
        }
        verifyNoInteractions(db);
    }
}
