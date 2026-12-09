package com.fixops.member.service;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AdminPermissionBatchTest {
    private final JdbcTemplate db=mock(JdbcTemplate.class);
    @Test void batchReturnsOwnerWithOneQuery(){
        when(db.queryForList(AdminPermissionPolicy.BATCH_CHECK,"WORKORDER_READ,WORKORDER_ASSIGN",20L,10L,1L))
            .thenReturn(List.of(Map.of("membership_id",5L,"kind","BUILDING","is_owner",true)));
        var result=AdminPermissionPolicy.requireBatch(db,10,1,20L,List.of("WORKORDER_READ","WORKORDER_ASSIGN"));
        assertEquals(new AdminPermissionPolicy.Decision(5L,"BUILDING","OWNER"),result);
        verify(db).queryForList(AdminPermissionPolicy.BATCH_CHECK,"WORKORDER_READ,WORKORDER_ASSIGN",20L,10L,1L);
        verifyNoMoreInteractions(db);
    }
    @Test void batchPreservesNullOrganizationScope(){
        when(db.queryForList(AdminPermissionPolicy.BATCH_CHECK,"STOCK_READ,PART_READ",null,10L,1L))
            .thenReturn(List.of(Map.of("membership_id",5L,"kind","FACTORY","is_owner",false)));
        assertEquals("DELEGATED",AdminPermissionPolicy.requireBatch(db,10,1,null,List.of("STOCK_READ","PART_READ")).adminKind());
    }
    @Test void missingOrPartialGrantDenied(){
        assertEquals(403,assertThrows(ResponseStatusException.class,()->AdminPermissionPolicy.requireBatch(db,10,1,20L,List.of("ASSET_READ","ASSET_WRITE"))).getStatusCode().value());
    }
    @Test void invalidOrDuplicatePermissionsNeverQuery(){
        assertThrows(ResponseStatusException.class,()->AdminPermissionPolicy.requireBatch(db,10,1,20L,List.of()));
        assertThrows(ResponseStatusException.class,()->AdminPermissionPolicy.requireBatch(db,10,1,20L,List.of("ASSET_READ","ASSET_READ")));
        assertThrows(ResponseStatusException.class,()->AdminPermissionPolicy.requireBatch(db,10,1,20L,List.of("ASSET_READ,ASSET_WRITE")));
        verifyNoInteractions(db);
    }
    @Test void unexpectedDecisionFailsClosed(){
        when(db.queryForList(AdminPermissionPolicy.BATCH_CHECK,"ASSET_READ",20L,10L,1L))
            .thenReturn(List.of(Map.of("membership_id",5L,"kind","BUILDING")));
        assertThrows(ResponseStatusException.class,()->AdminPermissionPolicy.requireBatch(db,10,1,20L,List.of("ASSET_READ")));
    }
}
