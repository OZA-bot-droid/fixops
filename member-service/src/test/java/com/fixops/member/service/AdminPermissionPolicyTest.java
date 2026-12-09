package com.fixops.member.service;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AdminPermissionPolicyTest {
    private final JdbcTemplate db=mock(JdbcTemplate.class);
    @Test void exactComplexPermissionAllowed(){
        when(db.queryForObject(AdminPermissionPolicy.CHECK,Boolean.class,"ROSTER_READ",20L,10L,1L)).thenReturn(true);
        assertDoesNotThrow(()->AdminPermissionPolicy.require(db,10,1,20L,"ROSTER_READ"));
    }
    @Test void allPermissionsRequired(){
        when(db.queryForObject(AdminPermissionPolicy.CHECK,Boolean.class,"HOUSEHOLD_ISSUE",20L,10L,1L)).thenReturn(true);
        when(db.queryForObject(AdminPermissionPolicy.CHECK,Boolean.class,"HOUSEHOLD_PROFILE_WRITE",20L,10L,1L)).thenReturn(false);
        assertEquals(403,assertThrows(ResponseStatusException.class,()->AdminPermissionPolicy.require(db,10,1,20L,"HOUSEHOLD_ISSUE","HOUSEHOLD_PROFILE_WRITE")).getStatusCode().value());
    }
    @Test void organizationScopePassedAsNull(){
        when(db.queryForObject(AdminPermissionPolicy.CHECK,Boolean.class,"STOCK_READ",null,10L,1L)).thenReturn(true);
        assertDoesNotThrow(()->AdminPermissionPolicy.require(db,10,1,null,"STOCK_READ"));
        verify(db).queryForObject(AdminPermissionPolicy.CHECK,Boolean.class,"STOCK_READ",null,10L,1L);
    }
    @Test void nullDecisionDenied(){
        assertEquals(403,assertThrows(ResponseStatusException.class,()->AdminPermissionPolicy.require(db,10,1,20L,"ROSTER_READ")).getStatusCode().value());
    }
    @Test void invalidInputsDeniedBeforeDatabase(){
        assertThrows(ResponseStatusException.class,()->AdminPermissionPolicy.require(db,0,1,20L,"ROSTER_READ"));
        assertThrows(ResponseStatusException.class,()->AdminPermissionPolicy.require(db,10,1,0L,"ROSTER_READ"));
        assertThrows(ResponseStatusException.class,()->AdminPermissionPolicy.require(db,10,1,20L));
        assertThrows(ResponseStatusException.class,()->AdminPermissionPolicy.require(db,10,1,20L,"ROSTER_READ","*"));
        verifyNoInteractions(db);
    }
    @Test void unknownCodeDeniedEvenForOwner(){
        when(db.queryForObject(AdminPermissionPolicy.CHECK,Boolean.class,"UNKNOWN_CODE",null,10L,1L)).thenReturn(false);
        assertThrows(ResponseStatusException.class,()->AdminPermissionPolicy.require(db,10,1,null,"UNKNOWN_CODE"));
    }
}
