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

class AssetOperationAuthorizationTest {
    final JdbcTemplate db=mock(JdbcTemplate.class);
    final String key="x".repeat(48);
    final InternalAuthorizationController controller=new InternalAuthorizationController(db,key,"y".repeat(48),"","");
    final JwtAuthenticationToken actor=new JwtAuthenticationToken(Jwt.withTokenValue("test").header("alg","RS256").subject("5").build());
    void check(String operation,Long complex){controller.checkAssetOperation("asset",key,new InternalAuthorizationController.AssetOperationScope(20L,complex,operation),actor);}
    @Test void technicianCanReadAssignedComplex(){
        when(db.queryForList(contains("om.role='TECHNICIAN'"),eq(20L),eq(5L),eq(30L),eq(30L)))
            .thenReturn(List.of(Map.of("id",6L,"kind","BUILDING")));
        assertDoesNotThrow(()->check("ASSET_READ",30L));
        verify(db,never()).queryForList(contains("with requested as"),any(),any(),any(),any());
    }
    @Test void writeDoesNotConsultTechnicianReadPolicy(){
        assertEquals(403,assertThrows(ResponseStatusException.class,()->check("ASSET_WRITE",30L)).getStatusCode().value());
        verify(db,never()).queryForList(contains("om.role='TECHNICIAN'"),any(),any(),any(),any());
    }
    @Test void locationStatusRequiresBothPermissions(){
        when(db.queryForList(contains("with requested as"),eq("LOCATION_WRITE,ASSET_WRITE"),eq(30L),eq(20L),eq(5L)))
            .thenReturn(List.of(Map.of("membership_id",6L,"kind","BUILDING","is_owner",false)));
        assertDoesNotThrow(()->check("LOCATION_STATUS_WRITE",30L));
        verify(db).queryForList(contains("with requested as"),eq("LOCATION_WRITE,ASSET_WRITE"),eq(30L),eq(20L),eq(5L));
    }
    @Test void categoryWriteRequiresOwnerAndOrganizationScope(){
        when(db.queryForList(contains("join organization_admin_owners own"),eq(20L),eq(5L)))
            .thenReturn(List.of(Map.of("id",6L,"kind","BUILDING")));
        assertDoesNotThrow(()->check("CATEGORY_WRITE",null));
        assertEquals(403,assertThrows(ResponseStatusException.class,()->check("CATEGORY_WRITE",30L)).getStatusCode().value());
    }
    @Test void categoryWriteWithoutOwnerDenied(){
        assertEquals(403,assertThrows(ResponseStatusException.class,()->check("CATEGORY_WRITE",null)).getStatusCode().value());
    }
    @Test void foreignServiceAndUnknownOperationDeniedBeforeDatabase(){
        assertThrows(ResponseStatusException.class,()->controller.checkAssetOperation("workorder","y".repeat(48),new InternalAuthorizationController.AssetOperationScope(20L,30L,"ASSET_READ"),actor));
        assertThrows(ResponseStatusException.class,()->check("WORKORDER_READ",30L));
        verifyNoInteractions(db);
    }
}
