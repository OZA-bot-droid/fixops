package com.fixops.member.web;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class InventoryOperationAuthorizationTest {
    final JdbcTemplate db=mock(JdbcTemplate.class);
    final String key="x".repeat(48);
    final InternalAuthorizationController controller=new InternalAuthorizationController(db,"","",key,"");
    final JwtAuthenticationToken actor=new JwtAuthenticationToken(Jwt.withTokenValue("test").header("alg","RS256").subject("5").build());
    void check(String operation,Long complex){
        controller.checkInventoryOperation("inventory",key,new InternalAuthorizationController.InventoryOperationScope(20L,complex,operation),actor);
    }
    @Test void delegatedAdminNeedsOrganizationPermission(){
        when(db.queryForList(contains("with requested as"),eq("PART_WRITE"),isNull(),eq(20L),eq(5L)))
            .thenReturn(List.of(Map.of("membership_id",6L,"kind","BUILDING","is_owner",false)));
        assertDoesNotThrow(()->check("PART_WRITE",null));
        when(db.queryForObject(contains("from complex_managements cm"),eq(Boolean.class),eq(20L),eq(30L))).thenReturn(true);
        assertDoesNotThrow(()->check("PART_WRITE",30L));
        assertThrows(ResponseStatusException.class,()->check("PART_WRITE",31L));
        assertThrows(ResponseStatusException.class,()->check("STOCK_WRITE",null));
    }
    @Test void technicianUsageRetainsComplexScope(){
        when(db.queryForList(contains("om.role='TECHNICIAN'"),eq(20L),eq(5L),eq(30L),eq(30L)))
            .thenReturn(List.of(Map.of("id",6L,"kind","BUILDING")));
        assertDoesNotThrow(()->check("STOCK_USAGE",30L));
        assertDoesNotThrow(()->check("PART_READ",30L));
        assertDoesNotThrow(()->check("PART_DEACTIVATE",30L));
        assertThrows(ResponseStatusException.class,()->check("PART_WRITE",30L));
        assertThrows(ResponseStatusException.class,()->check("PART_DEACTIVATE",31L));
        assertThrows(ResponseStatusException.class,()->check("STOCK_WRITE",30L));
        assertThrows(ResponseStatusException.class,()->check("STOCK_USAGE",31L));
    }
    @Test void factoryAdminCannotSupplyComplex(){
        when(db.queryForList(contains("with requested as"),eq("PART_WRITE"),isNull(),eq(20L),eq(5L)))
            .thenReturn(List.of(Map.of("membership_id",6L,"kind","FACTORY","is_owner",true)));
        assertDoesNotThrow(()->check("PART_DEACTIVATE",null));
        assertThrows(ResponseStatusException.class,()->check("PART_WRITE",30L));
    }
    @Test void requestApprovalChangeRequiresBothPermissions(){
        when(db.queryForList(contains("with requested as"),eq("PART_REQUEST_APPROVE"),isNull(),eq(20L),eq(5L)))
            .thenReturn(List.of(Map.of("membership_id",6L,"kind","FACTORY","is_owner",false)));
        assertDoesNotThrow(()->check("PART_REQUEST_APPROVE",null));
        assertThrows(ResponseStatusException.class,()->check("PART_REQUEST_APPROVE_CHANGE",null));
        when(db.queryForList(contains("with requested as"),eq("PART_REQUEST_APPROVE,PART_WRITE"),isNull(),eq(20L),eq(5L)))
            .thenReturn(List.of(Map.of("membership_id",6L,"kind","FACTORY","is_owner",false)));
        assertDoesNotThrow(()->check("PART_REQUEST_APPROVE_CHANGE",null));
    }
    @Test void technicianCanRequestButCannotApprove(){
        when(db.queryForList(contains("om.role='TECHNICIAN'"),eq(20L),eq(5L),eq(30L),eq(30L)))
            .thenReturn(List.of(Map.of("id",6L,"kind","BUILDING")));
        assertDoesNotThrow(()->check("PART_REQUEST_READ",30L));
        assertDoesNotThrow(()->check("PART_REQUEST_WRITE",30L));
        assertThrows(ResponseStatusException.class,()->check("PART_REQUEST_APPROVE",30L));
        assertThrows(ResponseStatusException.class,()->check("PART_REQUEST_APPROVE_CHANGE",30L));
    }
    @Test void unknownOperationAndForeignServiceDenied(){
        assertThrows(ResponseStatusException.class,()->check("WORKORDER_READ",null));
        assertThrows(ResponseStatusException.class,()->controller.checkInventoryOperation("asset",key,
            new InternalAuthorizationController.InventoryOperationScope(20L,null,"PART_READ"),actor));
        verifyNoInteractions(db);
    }

    @Test void aiCanOnlyRecheckPartReadUsingItsOwnKey(){
        String aiKey="a".repeat(48);
        var ai=new InternalAuthorizationController(db,"","",key,aiKey);
        when(db.queryForList(contains("with requested as"),eq("PART_READ"),isNull(),eq(20L),eq(5L)))
            .thenReturn(List.of(Map.of("membership_id",6L,"kind","FACTORY","is_owner",false)));
        var scope=new InternalAuthorizationController.InventoryOperationScope(20L,null,"PART_READ");
        assertDoesNotThrow(()->ai.checkInventoryOperation("ai",aiKey,scope,actor));
        assertThrows(ResponseStatusException.class,()->ai.checkInventoryOperation("ai",key,scope,actor));
        for(String op:List.of("PART_WRITE","STOCK_READ","STOCK_WRITE","STOCK_USAGE","PART_REQUEST_APPROVE"))
            assertThrows(ResponseStatusException.class,()->ai.checkInventoryOperation("ai",aiKey,
                new InternalAuthorizationController.InventoryOperationScope(20L,null,op),actor));
    }
    @Test void aiTechnicianReadUsesLiveScope(){
        String aiKey="a".repeat(48);
        var ai=new InternalAuthorizationController(db,"","",key,aiKey);
        when(db.queryForList(contains("om.role='TECHNICIAN'"),eq(20L),eq(5L),eq(30L),eq(30L)))
            .thenReturn(List.of(Map.of("id",6L,"kind","BUILDING")));
        assertDoesNotThrow(()->ai.checkInventoryOperation("ai",aiKey,
            new InternalAuthorizationController.InventoryOperationScope(20L,30L,"PART_READ"),actor));
        assertThrows(ResponseStatusException.class,()->ai.checkInventoryOperation("ai",aiKey,
            new InternalAuthorizationController.InventoryOperationScope(20L,31L,"PART_READ"),actor));
    }
}
