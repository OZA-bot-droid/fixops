package com.fixops.asset.asset.controller;

import com.fixops.asset.asset.entity.Asset;
import com.fixops.asset.asset.repository.AssetRepository;
import com.fixops.asset.common.security.AssetAuthorization;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class InternalNotificationAssetReadControllerTest {
    final String key="a".repeat(43);
    final AssetRepository assets=mock(AssetRepository.class);
    final AssetAuthorization auth=mock(AssetAuthorization.class);
    final InternalNotificationAssetReadController controller=new InternalNotificationAssetReadController(assets,auth,key);
    final InternalNotificationAssetReadController.Item item=new InternalNotificationAssetReadController.Item(5L,6L);
    final InternalNotificationAssetReadController.Check request=new InternalNotificationAssetReadController.Check(1L,2L,3L,4L,List.of(item));
    void grant(long member,long membership){when(auth.requireAssetRead("Bearer token",3L,4L)).thenReturn(new AssetAuthorization.Decision(member,membership,3L,"BUILDING","ADMIN",true,"PERSONAL",null));}
    @Test void invalidServiceKeyNeverCallsAuthorizationOrDatabase(){
        assertEquals(401,assertThrows(ResponseStatusException.class,()->controller.check("Bearer token","wrong",request)).getStatusCode().value());
        verifyNoInteractions(auth,assets);
    }
    @Test void differentMembershipCannotReadResources(){
        grant(1,9);
        assertEquals(403,assertThrows(ResponseStatusException.class,()->controller.check("Bearer token",key,request)).getStatusCode().value());
        verifyNoInteractions(assets);
    }
    @Test void onlyExactOrganizationComplexAndLocationAreReturned(){
        grant(1,2);var row=mock(Asset.class);when(row.getId()).thenReturn(5L);when(row.getOrganizationId()).thenReturn(3L);
        when(row.getComplexId()).thenReturn(4L);when(row.getLocationId()).thenReturn(6L);
        when(assets.findAllById(List.of(5L))).thenReturn(List.of(row));
        when(row.getName()).thenReturn("소방펌프");
        var result=controller.check("Bearer token",key,request).getBody();
        assertEquals(List.of(item),result.verified());
        assertEquals(java.util.Map.of("5","소방펌프"),result.resourceNames());
        when(row.getLocationId()).thenReturn(7L);
        var denied=controller.check("Bearer token",key,request).getBody();
        assertTrue(denied.verified().isEmpty());
        assertTrue(denied.resourceNames().isEmpty());
        when(row.getLocationId()).thenReturn(6L);when(row.getOrganizationId()).thenReturn(99L);
        assertTrue(controller.check("Bearer token",key,request).getBody().verified().isEmpty());
    }
}
