package com.fixops.asset.asset.controller;

import com.fixops.asset.asset.entity.Asset;
import com.fixops.asset.asset.repository.AssetRepository;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class InternalNotificationAssetControllerTest {
    private static final String KEY="a".repeat(48);
    private final AssetRepository assets=mock(AssetRepository.class);
    private final InternalNotificationAssetController api=new InternalNotificationAssetController(assets,KEY);

    private Asset asset(Long complex){
        var a=mock(Asset.class);
        when(a.getId()).thenReturn(1L);
        when(a.getOrganizationId()).thenReturn(2L);
        when(a.getComplexId()).thenReturn(complex);
        when(a.getLocationId()).thenReturn(4L);
        return a;
    }
    @Test void exactComplexAndLocationVerified(){
        when(assets.findByIdAndOrganizationIdAndComplexId(1L,2L,3L)).thenAnswer(invocation->Optional.of(asset(3L)));
        assertEquals(new InternalNotificationAssetController.Verified(1L,2L,3L,4L),
            api.check("Bearer "+KEY,new InternalNotificationAssetController.Check(1L,2L,3L,4L)));
    }
    @Test void nullComplexIsExactFactoryScopeNotWildcard(){
        when(assets.findByIdAndOrganizationIdAndComplexIdIsNull(1L,2L)).thenAnswer(invocation->Optional.of(asset(null)));
        assertEquals(new InternalNotificationAssetController.Verified(1L,2L,null,4L),
            api.check("Bearer "+KEY,new InternalNotificationAssetController.Check(1L,2L,null,4L)));
        verify(assets,never()).findByIdAndOrganizationIdAndComplexId(any(),any(),any());
    }
    @Test void wrongLocationOrForeignOrganizationNotFound(){
        when(assets.findByIdAndOrganizationIdAndComplexId(1L,2L,3L)).thenAnswer(invocation->Optional.of(asset(3L)));
        assertEquals(404,assertThrows(ResponseStatusException.class,()->api.check("Bearer "+KEY,
            new InternalNotificationAssetController.Check(1L,2L,3L,5L))).getStatusCode().value());
        when(assets.findByIdAndOrganizationIdAndComplexId(1L,9L,3L)).thenReturn(Optional.empty());
        assertEquals(404,assertThrows(ResponseStatusException.class,()->api.check("Bearer "+KEY,
            new InternalNotificationAssetController.Check(1L,9L,3L,4L))).getStatusCode().value());
    }
    @Test void credentialsAndInvalidScopeFailBeforeDatabase(){
        var request=new InternalNotificationAssetController.Check(1L,2L,3L,4L);
        assertEquals(401,assertThrows(ResponseStatusException.class,()->api.check("Bearer wrong",request)).getStatusCode().value());
        assertEquals(401,assertThrows(ResponseStatusException.class,()->new InternalNotificationAssetController(assets,"").check("Bearer ",request)).getStatusCode().value());
        assertEquals(400,assertThrows(ResponseStatusException.class,()->api.check("Bearer "+KEY,
            new InternalNotificationAssetController.Check(1L,2L,3L,null))).getStatusCode().value());
        verifyNoInteractions(assets);
    }
}
